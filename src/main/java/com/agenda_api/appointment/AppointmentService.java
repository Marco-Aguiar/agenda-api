package com.agenda_api.appointment;

import com.agenda_api.appointment.AppointmentDtos.AppointmentView;
import com.agenda_api.appointment.AppointmentDtos.CancelResult;
import com.agenda_api.appointment.AppointmentDtos.CompleteRequest;
import com.agenda_api.appointment.AppointmentDtos.CreateManualAppointmentRequest;
import com.agenda_api.appointment.AppointmentDtos.PublicAppointmentView;
import com.agenda_api.appointment.AppointmentDtos.RescheduleManualAppointmentRequest;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.catalog.CatalogService;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.customer.Customer;
import com.agenda_api.finance.FinanceDtos.PaymentRequest;
import com.agenda_api.finance.FinanceDtos.PaymentView;
import com.agenda_api.finance.PaymentRepository;
import com.agenda_api.finance.PaymentService;
import com.agenda_api.customer.CustomerService;
import com.agenda_api.notification.MessageTemplates;
import com.agenda_api.notification.NotificationService;
import com.agenda_api.notification.WhatsAppTemplateConfig;
import com.agenda_api.professional.ProfessionalService;
import com.agenda_api.scheduling.SlotFinder;
import com.agenda_api.tenant.Tenant;
import com.agenda_api.tenant.TenantService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** Operações do dia a dia sobre agendamentos existentes: agenda, conclusão, falta, cancelamento e remarcação. */
@Service
public class AppointmentService {

    private static final List<AppointmentStatus> HIDDEN_IN_AGENDA =
            List.of(AppointmentStatus.HOLD, AppointmentStatus.RESCHEDULED);

    private final AppointmentRepository appointments;
    private final CustomerService customers;
    private final ProfessionalService professionalService;
    private final BookingService booking;
    private final AvailabilityService availability;
    private final NotificationService notifications;
    private final CatalogService catalog;
    private final AppointmentViews views;
    private final TenantService tenants;
    private final com.agenda_api.integration.GoogleCalendarClient googleCalendar;
    private final PaymentService payments;
    private final PaymentRepository paymentRepository;
    private final Clock clock;

    public AppointmentService(AppointmentRepository appointments, CustomerService customers,
                              ProfessionalService professionalService, BookingService booking,
                              AvailabilityService availability, NotificationService notifications,
                              CatalogService catalog, AppointmentViews views, TenantService tenants,
                              com.agenda_api.integration.GoogleCalendarClient googleCalendar,
                              PaymentService payments, PaymentRepository paymentRepository, Clock clock) {
        this.payments = payments;
        this.paymentRepository = paymentRepository;
        this.appointments = appointments;
        this.customers = customers;
        this.professionalService = professionalService;
        this.booking = booking;
        this.availability = availability;
        this.notifications = notifications;
        this.catalog = catalog;
        this.views = views;
        this.tenants = tenants;
        this.googleCalendar = googleCalendar;
        this.clock = clock;
    }

    // ------------------------------------------------------------- painel

    /** Agenda do período (datas no fuso do estabelecimento). O profissional só vê a própria. */
    @Transactional(readOnly = true)
    public List<AppointmentView> agenda(LocalDate from, LocalDate to, UUID professionalFilter) {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        if (to.isBefore(from) || to.isAfter(from.plusDays(62))) {
            throw ApiException.badRequest("Período inválido (máximo de 62 dias)");
        }
        ZoneId zone = ZoneId.of(tenants.current().getTimezone());
        Instant start = from.atStartOfDay(zone).toInstant();
        Instant end = to.plusDays(1).atStartOfDay(zone).toInstant();
        UUID own = professionalService.currentProfessionalId();
        UUID target = own != null ? own : professionalFilter;
        List<Appointment> list = target != null
                ? appointments.findForProfessionalInRange(target, start, end, HIDDEN_IN_AGENDA)
                : appointments.findInRange(start, end, HIDDEN_IN_AGENDA);
        return views.staff(list);
    }

    /**
     * Agendamento manual (telefone/balcão): nasce confirmado, sem código.
     * Profissional logado só cria para si; dono/gerente para qualquer um.
     */
    @Transactional
    public AppointmentView createManual(CreateManualAppointmentRequest r) {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        if (r == null || r.serviceId() == null || r.startAt() == null) {
            throw ApiException.badRequest("Informe serviço e horário");
        }
        UUID professionalId = staffProfessionalTarget(r.professionalId());
        Customer customer = manualCustomer(r);
        boolean notifyCustomer = r.notifyCustomer() == null || r.notifyCustomer();
        Appointment created = booking.placeConfirmedByStaff(customer, r.serviceId(), professionalId,
                r.startAt(), null, notifyCustomer);
        return view(created);
    }

    /** Remarcação pela equipe: não conta como falta e o novo agendamento nasce com origem PANEL. */
    @Transactional
    public AppointmentView rescheduleByStaff(UUID id, RescheduleManualAppointmentRequest r) {
        Appointment old = staffOwned(id);
        if (r == null || r.startAt() == null) throw ApiException.badRequest("Informe o novo horário");
        if (old.getStatus() != AppointmentStatus.CONFIRMED) {
            throw ApiException.conflict("Só agendamentos confirmados podem ser remarcados");
        }
        boolean anyProfessional = Boolean.TRUE.equals(r.anyProfessional());
        UUID professionalId = anyProfessional ? null
                : staffProfessionalTarget(r.professionalId() != null ? r.professionalId() : old.getProfessionalId());
        Customer customer = customers.require(old.getCustomerId());
        boolean notifyCustomer = r.notifyCustomer() == null || r.notifyCustomer();

        old.markRescheduled(clock.instant(), false);
        appointments.saveAndFlush(old); // libera o horário antigo antes de procurar o novo
        Appointment created = booking.placeConfirmedByStaff(customer, old.getServiceId(), professionalId,
                r.startAt(), old.getId(), false);

        Tenant tenant = tenants.current();
        ZoneId zone = ZoneId.of(tenant.getTimezone());
        String serviceName = catalog.require(old.getServiceId()).getName();
        String fromWhen = MessageTemplates.when(old.getStartAt(), zone);
        String toWhen = MessageTemplates.when(created.getStartAt(), zone);
        notifications.toStaffTemplate(created.getProfessionalId(), created.getId(), "BOOKING_RESCHEDULED",
                MessageTemplates.staffRescheduledByCustomer(customer.getName(), serviceName, fromWhen, toWhen),
                WhatsAppTemplateConfig.STAFF_BOOKING_RESCHEDULED,
                List.of(customer.getName(), serviceName, fromWhen, toWhen));
        if (notifyCustomer) {
            notifications.toCustomerTemplate(customer.getId(), "BOOKING_RESCHEDULED", created.getId(),
                    MessageTemplates.customerRescheduled(serviceName, fromWhen, toWhen),
                    WhatsAppTemplateConfig.BOOKING_RESCHEDULED,
                    List.of(serviceName, fromWhen, toWhen));
        }
        googleCalendar.cancelEvent(old.getProfessionalId(), old.getGoogleEventId());
        return view(created);
    }

    private Customer manualCustomer(CreateManualAppointmentRequest r) {
        if (r.customerId() != null) return customers.require(r.customerId());
        if (r.customerName() == null || r.customerName().isBlank()
                || r.customerPhone() == null || r.customerPhone().isBlank()) {
            throw ApiException.badRequest("Informe o cliente ou nome e celular");
        }
        return customers.findOrCreate(r.customerName().trim(), r.customerEmail(), r.customerPhone());
    }

    /** Profissional logado só agenda para si; dono/gerente escolhem qualquer um (ou qualquer disponível). */
    private UUID staffProfessionalTarget(UUID requested) {
        UUID own = professionalService.currentProfessionalId();
        if (own == null) return requested;
        if (requested != null && !requested.equals(own)) {
            throw ApiException.forbidden("Você só pode agendar para si mesmo");
        }
        return own;
    }

    /**
     * Conclui separando comparecimento de pagamento. Com valor e forma, o pagamento já fica confirmado
     * (com o snapshot da comissão). Sem corpo, conclui com pagamento pendente. attended=false é falta.
     */
    @Transactional
    public AppointmentView complete(UUID id, CompleteRequest r) {
        if (r != null && Boolean.FALSE.equals(r.attended())) {
            if (r.paidCents() != null || r.paymentMethod() != null) {
                throw ApiException.badRequest("Falta não tem pagamento. Envie só attended=false");
            }
            return noShow(id);
        }
        Appointment a = staffOwned(id);
        requireConfirmedAndStarted(a);
        a.complete(clock.instant());
        appointments.saveAndFlush(a);
        if (r != null && (r.paidCents() != null || r.paymentMethod() != null)) {
            payments.confirm(a.getId(), a.getProfessionalId(), a.getCustomerId(), a.getStartAt(),
                    new PaymentRequest(r.paidCents(), r.paymentMethod()));
        }
        return view(a);
    }

    /** Confirma o pagamento de um atendimento concluído ou corrige o já confirmado (a versão anterior fica no histórico). */
    @Transactional
    public AppointmentView confirmPayment(UUID id, PaymentRequest r) {
        Appointment a = staffOwned(id);
        if (a.getStatus() != AppointmentStatus.COMPLETED) {
            throw ApiException.conflict("Só atendimentos concluídos recebem pagamento");
        }
        payments.confirm(a.getId(), a.getProfessionalId(), a.getCustomerId(), a.getStartAt(), r);
        return view(a);
    }

    @Transactional(readOnly = true)
    public List<PaymentView> paymentHistory(UUID id) {
        return payments.history(staffOwned(id).getId());
    }

    /** Vale também para o concluído que ainda está pendente de confirmação (ex.: conclusão automática). */
    @Transactional
    public AppointmentView noShow(UUID id) {
        Appointment a = staffOwned(id);
        if (a.getStatus() == AppointmentStatus.COMPLETED) {
            if (paymentRepository.findByAppointmentIdAndSupersededAtIsNull(id).isPresent()) {
                throw ApiException.conflict("Este atendimento já tem pagamento confirmado");
            }
        } else {
            requireConfirmedAndStarted(a);
        }
        a.markNoShow(clock.instant());
        customers.require(a.getCustomerId()).addAbsence();
        return view(appointments.saveAndFlush(a));
    }

    /** O profissional ou o dono cancela. O cliente é avisado por WhatsApp, com sugestões de novo horário. */
    @Transactional
    public AppointmentView cancelByStaff(UUID id) {
        Appointment a = staffOwned(id);
        if (a.getStatus() != AppointmentStatus.CONFIRMED) throw ApiException.conflict("Só agendamentos confirmados podem ser cancelados");
        Instant now = clock.instant();
        a.cancel(now, false);
        appointments.saveAndFlush(a);

        Tenant tenant = tenants.current();
        ZoneId zone = ZoneId.of(tenant.getTimezone());
        List<String> suggestions = availability
                .search(a.getServiceId(), a.getProfessionalId(), a.getStartAt().plus(Duration.ofMinutes(1)))
                .suggestions().stream().map(s -> MessageTemplates.when(s.start(), zone)).toList();
        String serviceName = catalog.require(a.getServiceId()).getName();
        String when = MessageTemplates.when(a.getStartAt(), zone);
        notifications.toCustomerTemplate(a.getCustomerId(), "BOOKING_CANCELLED_BY_STAFF", a.getId(),
                MessageTemplates.cancelledByStaff(tenant.getName(), serviceName, when, suggestions),
                WhatsAppTemplateConfig.BOOKING_CANCELLED_BY_STAFF,
                List.of(tenant.getName(), serviceName, when,
                        suggestions.isEmpty() ? "sem horários sugeridos" : String.join(", ", suggestions)));
        googleCalendar.cancelEvent(a.getProfessionalId(), a.getGoogleEventId());
        return view(a);
    }

    // -------------------------------------------------------------- cliente

    @Transactional(readOnly = true)
    public List<PublicAppointmentView> upcomingForCustomer(UUID customerId) {
        return views.customer(appointments.findByCustomerIdAndStatusAndEndAtAfterOrderByStartAtAsc(
                customerId, AppointmentStatus.CONFIRMED, clock.instant()));
    }

    /** Cancelar fora da antecedência mínima é permitido, mas conta como falta. */
    @Transactional
    public CancelResult cancelByCustomer(UUID customerId, UUID id) {
        Appointment a = customerOwned(customerId, id);
        Instant now = clock.instant();
        Tenant tenant = tenants.current();
        boolean late = isLate(a, tenant, now);
        a.cancel(now, late);
        if (late) customers.require(customerId).addAbsence();
        appointments.saveAndFlush(a);

        ZoneId zone = ZoneId.of(tenant.getTimezone());
        Customer customer = customers.require(customerId);
        String serviceName = catalog.require(a.getServiceId()).getName();
        String when = MessageTemplates.when(a.getStartAt(), zone);
        notifications.toStaffTemplate(a.getProfessionalId(), a.getId(), "BOOKING_CANCELLED_BY_CUSTOMER",
                MessageTemplates.staffCancelledByCustomer(customer.getName(), serviceName, when, late),
                WhatsAppTemplateConfig.STAFF_BOOKING_CANCELLED_BY_CUSTOMER,
                List.of(customer.getName(), serviceName, when,
                        late ? "fora da antecedência mínima" : "dentro da antecedência mínima"));
        notifications.toCustomerTemplate(customerId, "BOOKING_CANCELLED_BY_CUSTOMER", a.getId(),
                MessageTemplates.customerCancelledOwn(serviceName, when),
                WhatsAppTemplateConfig.BOOKING_CANCELLED_BY_CUSTOMER,
                List.of(serviceName, when));
        googleCalendar.cancelEvent(a.getProfessionalId(), a.getGoogleEventId());
        return new CancelResult(late);
    }

    /**
     * Remarca para outro horário do mesmo serviço. O horário antigo é liberado primeiro; se o novo não estiver
     * disponível, tudo é desfeito. Remarcar fora da antecedência mínima conta como falta.
     *
     * @param preferredProfessionalId null mantém o mesmo profissional; use anyProfessional para qualquer um
     */
    @Transactional
    public PublicAppointmentView reschedule(UUID customerId, UUID id, Instant newStart, UUID preferredProfessionalId,
                                            boolean anyProfessional) {
        Appointment old = customerOwned(customerId, id);
        Instant now = clock.instant();
        Tenant tenant = tenants.current();
        boolean late = isLate(old, tenant, now);
        Customer customer = customers.require(customerId);

        UUID professional = anyProfessional ? null
                : preferredProfessionalId != null ? preferredProfessionalId : old.getProfessionalId();
        old.markRescheduled(now, late);
        if (late) customer.addAbsence();
        appointments.saveAndFlush(old); // libera o horário antigo antes de procurar o novo

        Appointment created = booking.placeConfirmed(customer, old.getServiceId(), professional, newStart,
                old.getSource(), old.getId());

        ZoneId zone = ZoneId.of(tenant.getTimezone());
        String serviceName = catalog.require(old.getServiceId()).getName();
        String fromWhen = MessageTemplates.when(old.getStartAt(), zone);
        String toWhen = MessageTemplates.when(created.getStartAt(), zone);
        notifications.toStaffTemplate(created.getProfessionalId(), created.getId(), "BOOKING_RESCHEDULED",
                MessageTemplates.staffRescheduledByCustomer(customer.getName(), serviceName, fromWhen, toWhen),
                WhatsAppTemplateConfig.STAFF_BOOKING_RESCHEDULED,
                List.of(customer.getName(), serviceName, fromWhen, toWhen));
        notifications.toCustomerTemplate(customerId, "BOOKING_RESCHEDULED", created.getId(),
                MessageTemplates.customerRescheduled(serviceName, fromWhen, toWhen),
                WhatsAppTemplateConfig.BOOKING_RESCHEDULED,
                List.of(serviceName, fromWhen, toWhen));
        googleCalendar.cancelEvent(old.getProfessionalId(), old.getGoogleEventId());
        return views.customer(List.of(created)).get(0);
    }

    // ----------------------------------------------------------------- jobs

    @Transactional
    public int expireHolds() {
        return appointments.deleteExpiredHolds(clock.instant());
    }

    /**
     * Atendimentos confirmados que ninguém marcou viram concluídos após X horas (configurável pelo dono).
     * Nenhum pagamento é criado: ficam com pagamento pendente até a equipe confirmar valor ou marcar falta.
     */
    @Transactional
    public int autoComplete() {
        Instant now = clock.instant();
        Instant limit = now.minus(Duration.ofHours(tenants.current().getAutoCompleteHours()));
        List<Appointment> due = appointments.findByStatusAndEndAtBefore(AppointmentStatus.CONFIRMED, limit);
        due.forEach(a -> a.complete(now));
        appointments.saveAll(due);
        return due.size();
    }

    // ---------------------------------------------------------------- apoio

    private Appointment staffOwned(UUID id) {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        Appointment a = appointments.findById(id).orElseThrow(() -> ApiException.notFound("Agendamento não encontrado"));
        UUID own = professionalService.currentProfessionalId();
        if (own != null && !own.equals(a.getProfessionalId())) {
            throw ApiException.forbidden("Este agendamento não é seu");
        }
        return a;
    }

    private Appointment customerOwned(UUID customerId, UUID id) {
        Appointment a = appointments.findById(id).orElseThrow(() -> ApiException.notFound("Agendamento não encontrado"));
        if (!a.getCustomerId().equals(customerId)) throw ApiException.notFound("Agendamento não encontrado");
        if (a.getStatus() != AppointmentStatus.CONFIRMED) {
            throw ApiException.conflict("Este agendamento não pode mais ser alterado");
        }
        if (!clock.instant().isBefore(a.getStartAt())) throw ApiException.conflict("Este atendimento já começou");
        return a;
    }

    private void requireConfirmedAndStarted(Appointment a) {
        if (a.getStatus() != AppointmentStatus.CONFIRMED) throw ApiException.conflict("O agendamento não está confirmado");
        if (clock.instant().isBefore(a.getStartAt())) throw ApiException.badRequest("O atendimento ainda não começou");
    }

    private static boolean isLate(Appointment a, Tenant tenant, Instant now) {
        return now.isAfter(a.getStartAt().minus(Duration.ofMinutes(tenant.getMinCancelNoticeMin())));
    }

    private AppointmentView view(Appointment a) {
        return views.staff(List.of(a)).get(0);
    }
}
