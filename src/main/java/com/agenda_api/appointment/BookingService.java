package com.agenda_api.appointment;

import com.agenda_api.catalog.CatalogItem;
import com.agenda_api.catalog.CatalogService;
import com.agenda_api.common.PhoneNumbers;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.customer.Customer;
import com.agenda_api.customer.CustomerService;
import com.agenda_api.notification.MessageTemplates;
import com.agenda_api.notification.NotificationService;
import com.agenda_api.notification.WhatsAppTemplateConfig;
import com.agenda_api.professional.Professional;
import com.agenda_api.professional.ProfessionalRepository;
import com.agenda_api.professional.ServiceOffer;
import com.agenda_api.rotation.RotationService;
import com.agenda_api.scheduling.SlotFinder;
import com.agenda_api.tenant.Tenant;
import com.agenda_api.tenant.TenantService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/** Criação de agendamentos: reserva temporária com verificação (link público) e confirmação direta (bot). */
@Service
public class BookingService {

    public static final Duration HOLD_TTL = Duration.ofMinutes(10);
    public static final int MAX_ACTIVE_APPOINTMENTS = 5;
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    public record HoldResult(UUID appointmentId, UUID professionalId, Instant startAt, Instant holdExpiresAt) {}

    private final AppointmentRepository appointments;
    private final AvailabilityService availability;
    private final CatalogService catalog;
    private final CustomerService customers;
    private final ProfessionalRepository professionals;
    private final VerificationService verification;
    private final NotificationService notifications;
    private final TenantService tenants;
    private final com.agenda_api.integration.GoogleCalendarClient googleCalendar;
    private final RotationService rotation;
    private final Clock clock;

    public BookingService(AppointmentRepository appointments, AvailabilityService availability, CatalogService catalog,
                          CustomerService customers, ProfessionalRepository professionals,
                          VerificationService verification, NotificationService notifications, TenantService tenants,
                          com.agenda_api.integration.GoogleCalendarClient googleCalendar,
                          RotationService rotation, Clock clock) {
        this.rotation = rotation;
        this.appointments = appointments;
        this.availability = availability;
        this.catalog = catalog;
        this.customers = customers;
        this.professionals = professionals;
        this.verification = verification;
        this.notifications = notifications;
        this.tenants = tenants;
        this.googleCalendar = googleCalendar;
        this.clock = clock;
    }

    /** Passo 1 do link público: reserva o horário por 10 minutos e envia o código por WhatsApp. */
    @Transactional
    public HoldResult hold(UUID itemId, UUID preferredProfessionalId, Instant start, String name, String email,
                           String phone) {
        if (name == null || name.isBlank()) throw ApiException.badRequest("Nome é obrigatório");
        if (email == null || !EMAIL.matcher(email.trim()).matches()) throw ApiException.badRequest("E-mail inválido");
        String normalizedPhone = PhoneNumbers.normalize(phone);

        Customer customer = customers.findOrCreate(name, email, normalizedPhone);
        Appointment held = place(customer, itemId, preferredProfessionalId, start, AppointmentSource.LINK, true, null);

        String code = verification.issue(normalizedPhone, held.getId(), VerificationService.BOOKING);
        notifications.verificationCodeToCustomer(customer.getId(), held.getId(), code);
        return new HoldResult(held.getId(), held.getProfessionalId(), held.getStartAt(), held.getHoldExpiresAt());
    }

    /** Cliente autenticado com telefone já verificado: confirma o agendamento sem enviar código. */
    @Transactional
    public Appointment holdAndConfirm(UUID customerId, UUID itemId, UUID preferredProfessionalId, Instant start) {
        Customer customer = customers.require(customerId);
        Appointment a = place(customer, itemId, preferredProfessionalId, start, AppointmentSource.LINK, false, null);
        a.confirm(clock.instant());
        appointments.saveAndFlush(a);
        notifyNewBooking(a, customer, true, true);
        return a;
    }

    /**
     * Passo 2: confere o código e confirma. Falhas de código ficam registradas (noRollbackFor); por isso a
     * validação vem antes de qualquer alteração.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public Appointment confirm(UUID appointmentId, String code) {
        Instant now = clock.instant();
        Appointment a = appointments.findById(appointmentId)
                .orElseThrow(() -> ApiException.notFound("Reserva não encontrada"));
        if (a.getStatus() != AppointmentStatus.HOLD) throw ApiException.conflict("Esta reserva já foi concluída");
        if (a.getHoldExpiresAt().isBefore(now)) {
            throw ApiException.gone("A reserva expirou. Escolha o horário novamente");
        }
        Customer customer = customers.require(a.getCustomerId());
        verification.verify(customer.getPhone(), appointmentId, VerificationService.BOOKING, code);

        a.confirm(now);
        customer.markPhoneVerified(now);
        // Reserva sem preferência: o profissional foi escolhido na reserva; a vez só conta agora.
        if (a.isViaRotation()) {
            rotation.lock();
            rotation.countTurn(a);
        }
        appointments.saveAndFlush(a);
        notifyNewBooking(a, customer, true, true);
        return a;
    }

    /** Reenvio de código: invalida o anterior, gera novo e reenvia por WhatsApp. Exige status HOLD. */
    @Transactional
    public void resendCode(UUID appointmentId) {
        Appointment a = appointments.findById(appointmentId)
                .orElseThrow(() -> ApiException.notFound("Reserva não encontrada"));
        if (a.getStatus() != AppointmentStatus.HOLD) throw ApiException.conflict("Esta reserva já foi concluída");
        if (a.getHoldExpiresAt().isBefore(clock.instant())) {
            throw ApiException.gone("A reserva expirou. Escolha o horário novamente");
        }
        Customer customer = customers.require(a.getCustomerId());
        String code = verification.reissue(customer.getPhone(), appointmentId);
        notifications.verificationCodeToCustomer(customer.getId(), appointmentId, code);
    }

    /** Link público, área do cliente: envia um código para o celular, se ele já for cliente. Sempre responde igual. */
    @Transactional
    public void requestAccessCode(String phone) {
        String normalized = PhoneNumbers.normalize(phone);
        Customer customer = customers.findByPhone(normalized);
        if (customer == null) return; // não revela se o número existe
        String code = verification.issue(normalized, null, VerificationService.ACCESS);
        notifications.verificationCodeToCustomer(customer.getId(), null, code);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public Customer verifyAccessCode(String phone, String code) {
        String normalized = PhoneNumbers.normalize(phone);
        Customer customer = customers.findByPhone(normalized);
        if (customer == null) throw ApiException.badRequest("Código inválido ou expirado");
        verification.verify(normalized, null, VerificationService.ACCESS, code);
        return customer;
    }

    /** Bot de WhatsApp e remarcação: o celular já é conhecido, então o agendamento nasce confirmado. */
    @Transactional
    public Appointment placeConfirmed(Customer customer, UUID itemId, UUID preferredProfessionalId, Instant start,
                                      AppointmentSource source, UUID rescheduledFrom) {
        return placeConfirmed(customer, itemId, preferredProfessionalId, start, source, rescheduledFrom,
                true, true, true);
    }

    /**
     * Painel: a equipe cria/remarca para cliente de telefone ou balcão.
     * Não exige código, não barra cliente bloqueado nem o teto de agendamentos
     * ativos (decisão consciente da equipe), mas respeita grade, janela de
     * trabalho e conflito de horário como qualquer outro canal.
     */
    @Transactional
    public Appointment placeConfirmedByStaff(Customer customer, UUID itemId, UUID preferredProfessionalId,
                                             Instant start, UUID rescheduledFrom, boolean notifyCustomer) {
        return placeConfirmed(customer, itemId, preferredProfessionalId, start, AppointmentSource.PANEL,
                rescheduledFrom, false, notifyCustomer, false);
    }

    private Appointment placeConfirmed(Customer customer, UUID itemId, UUID preferredProfessionalId, Instant start,
                                       AppointmentSource source, UUID rescheduledFrom,
                                       boolean notifyStaff, boolean notifyCustomer,
                                       boolean enforceCustomerLimits) {
        Appointment a = place(customer, itemId, preferredProfessionalId, start, source, false, rescheduledFrom,
                enforceCustomerLimits);
        if (rescheduledFrom == null) {
            notifyNewBooking(a, customer, notifyStaff, notifyCustomer);
        } else {
            // A remarcação já avisa cliente e equipe no AppointmentService,
            // mas o novo horário também precisa nascer no Google Agenda.
            syncGoogleEvent(a, customer);
        }
        return a;
    }

    private Appointment place(Customer customer, UUID itemId, UUID preferredProfessionalId, Instant start,
                              AppointmentSource source, boolean hold, UUID rescheduledFrom) {
        return place(customer, itemId, preferredProfessionalId, start, source, hold, rescheduledFrom, true);
    }

    private Appointment place(Customer customer, UUID itemId, UUID preferredProfessionalId, Instant start,
                              AppointmentSource source, boolean hold, UUID rescheduledFrom,
                              boolean enforceCustomerLimits) {
        Instant now = clock.instant();
        if (customer.getAnonymizedAt() != null) {
            throw ApiException.conflict("Este cadastro foi excluído. Faça um novo agendamento informando seus dados");
        }
        if (enforceCustomerLimits && customers.isBlocked(customer.getId())) {
            throw ApiException.forbidden("Você está bloqueado neste estabelecimento. Procure o atendimento presencial");
        }
        if (enforceCustomerLimits
                && appointments.countActiveByCustomer(customer.getId(), now) >= MAX_ACTIVE_APPOINTMENTS) {
            throw ApiException.conflict("Você já tem " + MAX_ACTIVE_APPOINTMENTS + " agendamentos ativos");
        }
        // Sem profissional escolhido, quem decide é o rodízio. A fila fica travada até o fim da
        // transação: duas escolhas simultâneas não leem a mesma ordem nem pegam a mesma vez.
        boolean viaRotation = preferredProfessionalId == null;
        if (viaRotation) rotation.lock();
        appointments.deleteExpiredHolds(now); // libera horários de reservas vencidas
        appointments.flush();

        CatalogItem item = catalog.requireActive(itemId);
        // Painel (sem limites de cliente): a equipe pode escolher um profissional sem fonte da agenda.
        var outcome = availability.searchDetailed(item.getId(), preferredProfessionalId, start, !enforceCustomerLimits);
        SlotFinder.Result result = outcome.result();
        if (!result.available()) {
            String message = outcome.unavailableReason() + ".";
            if (!result.suggestions().isEmpty()) {
                var next = result.suggestions().get(0);
                String professionalName = professionals.findById(next.professionalId())
                        .map(Professional::getDisplayName).orElse("profissional");
                message += " Próximo horário livre: "
                        + MessageTemplates.when(next.start(), ZoneId.of(tenants.current().getTimezone()))
                        + " com " + professionalName + ".";
            }
            throw ApiException.conflict(message);
        }

        UUID professionalId = result.exact().professionalId();
        ServiceOffer offer = availability.offerFor(professionalId, itemId)
                .orElseThrow(() -> ApiException.conflict("Serviço indisponível para este profissional"));
        Professional professional = professionals.findById(professionalId)
                .orElseThrow(() -> ApiException.notFound("Profissional não encontrado"));

        Instant end = start.plus(Duration.ofMinutes(offer.getDurationMin() + professional.getBufferMin()));
        Appointment a = new Appointment(TenantContext.require(), customer.getId(), professionalId, itemId, start, end,
                hold ? AppointmentStatus.HOLD : AppointmentStatus.CONFIRMED, source, offer.getDurationMin(),
                offer.getPriceCents());
        if (hold) a.setHoldExpiresAt(now.plus(HOLD_TTL));
        a.setRescheduledFrom(rescheduledFrom);
        a.setViaRotation(viaRotation);
        if (!hold) rotation.countTurn(a); // reserva (hold) só conta quando for confirmada
        try {
            return appointments.saveAndFlush(a);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("Esse horário acabou de ser ocupado. Escolha outro");
        }
    }

    private void notifyNewBooking(Appointment a, Customer customer, boolean notifyStaff, boolean notifyCustomer) {
        Tenant tenant = tenants.current();
        String serviceName = catalog.require(a.getServiceId()).getName();
        String when = MessageTemplates.when(a.getStartAt(), ZoneId.of(tenant.getTimezone()));
        Professional professional = professionals.findById(a.getProfessionalId()).orElse(null);
        String professionalName = professional != null ? professional.getDisplayName() : "profissional";

        if (notifyStaff) {
            notifications.toStaffTemplate(a.getProfessionalId(), a.getId(), "BOOKING_CREATED",
                    MessageTemplates.staffNewBooking(customer.getName(), serviceName, when),
                    WhatsAppTemplateConfig.STAFF_BOOKING_CREATED,
                    List.of(customer.getName(), serviceName, when));
        }
        if (notifyCustomer) {
            notifications.toCustomerTemplate(customer.getId(), "BOOKING_CONFIRMED", a.getId(),
                    MessageTemplates.bookingConfirmed(tenant.getName(), serviceName, professionalName, when),
                    WhatsAppTemplateConfig.BOOKING_CONFIRMED,
                    List.of(tenant.getName(), serviceName, professionalName, when));
        }

        syncGoogleEvent(a, customer, tenant, serviceName, professional);
    }

    private void syncGoogleEvent(Appointment a, Customer customer) {
        Tenant tenant = tenants.current();
        String serviceName = catalog.require(a.getServiceId()).getName();
        Professional professional = professionals.findById(a.getProfessionalId()).orElse(null);
        syncGoogleEvent(a, customer, tenant, serviceName, professional);
    }

    private void syncGoogleEvent(Appointment a, Customer customer, Tenant tenant,
                                 String serviceName, Professional professional) {
        if (professional == null) return;

        String eventId = googleCalendar.createEvent(
                a.getProfessionalId(),
                serviceName + " — " + customer.getName(),
                "Cliente: " + customer.getName() + "\nTelefone: " + customer.getPhone(),
                a.getStartAt(), a.getEndAt(), tenant.getTimezone(),
                customer.getName(), customer.getEmail());
        if (eventId != null) {
            a.setGoogleEventId(eventId);
            appointments.save(a);
        }
    }
}