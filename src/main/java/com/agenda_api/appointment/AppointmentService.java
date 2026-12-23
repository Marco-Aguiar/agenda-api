package com.agenda_api.appointment;

import com.agenda_api.appointment.AppointmentDtos.AppointmentView;
import com.agenda_api.appointment.AppointmentDtos.CancelResult;
import com.agenda_api.appointment.AppointmentDtos.PublicAppointmentView;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.catalog.CatalogService;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.customer.Customer;
import com.agenda_api.customer.CustomerService;
import com.agenda_api.notification.MessageTemplates;
import com.agenda_api.notification.NotificationService;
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
    private final Clock clock;

    public AppointmentService(AppointmentRepository appointments, CustomerService customers,
                              ProfessionalService professionalService, BookingService booking,
                              AvailabilityService availability, NotificationService notifications,
                              CatalogService catalog, AppointmentViews views, TenantService tenants,
                              com.agenda_api.integration.GoogleCalendarClient googleCalendar, Clock clock) {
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

    @Transactional
    public AppointmentView complete(UUID id) {
        Appointment a = staffOwned(id);
        requireConfirmedAndStarted(a);
        a.complete(clock.instant());
        return view(appointments.saveAndFlush(a));
    }

    @Transactional
    public AppointmentView noShow(UUID id) {
        Appointment a = staffOwned(id);
        requireConfirmedAndStarted(a);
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
        notifications.toCustomer(a.getCustomerId(), "BOOKING_CANCELLED_BY_STAFF", a.getId(),
                MessageTemplates.cancelledByStaff(tenant.getName(), catalog.require(a.getServiceId()).getName(),
                        MessageTemplates.when(a.getStartAt(), zone), suggestions));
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
        notifications.toStaff(a.getProfessionalId(), a.getId(), "BOOKING_CANCELLED_BY_CUSTOMER",
                MessageTemplates.staffCancelledByCustomer(customer.getName(), serviceName, when, late));
        notifications.toCustomer(customerId, "BOOKING_CANCELLED_BY_CUSTOMER", a.getId(),
                MessageTemplates.customerCancelledOwn(serviceName, when));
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
        notifications.toStaff(created.getProfessionalId(), created.getId(), "BOOKING_RESCHEDULED",
                MessageTemplates.staffRescheduledByCustomer(customer.getName(), serviceName, fromWhen, toWhen));
        notifications.toCustomer(customerId, "BOOKING_RESCHEDULED", created.getId(),
                MessageTemplates.customerRescheduled(serviceName, fromWhen, toWhen));
        googleCalendar.cancelEvent(old.getProfessionalId(), old.getGoogleEventId());
        return views.customer(List.of(created)).get(0);
    }

    // ----------------------------------------------------------------- jobs

    @Transactional
    public int expireHolds() {
        return appointments.deleteExpiredHolds(clock.instant());
    }

    /** Atendimentos confirmados que ninguém marcou viram concluídos após X horas (configurável pelo dono). */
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
