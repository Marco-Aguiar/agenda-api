package com.agenda_api.legal;

import com.agenda_api.appointment.Appointment;
import com.agenda_api.appointment.AppointmentRepository;
import com.agenda_api.appointment.AppointmentSource;
import com.agenda_api.appointment.AppointmentStatus;
import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.catalog.CatalogItem;
import com.agenda_api.catalog.CatalogItemRepository;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.customer.Customer;
import com.agenda_api.customer.CustomerRepository;
import com.agenda_api.customer.CustomerService;
import com.agenda_api.finance.PaymentMethod;
import com.agenda_api.finance.PaymentRepository;
import com.agenda_api.integration.GoogleCalendarClient;
import com.agenda_api.legal.ConsentService.ConsentStatus;
import com.agenda_api.legal.ConsentService.ConsentView;
import com.agenda_api.professional.Professional;
import com.agenda_api.professional.ProfessionalRepository;
import com.agenda_api.reactivation.ReactivationContactRepository;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Direitos do titular exercidos pelo estabelecimento (controlador): exportar os dados de um cliente,
 * registrar consentimento pelo painel e excluir o cliente por anonimização.
 */
@Service
public class CustomerPrivacyService {

    public record CustomerData(UUID id, String name, String phone, String email, Instant phoneVerifiedAt,
                               Instant customerSince, Instant anonymizedAt) {}

    public record AppointmentData(UUID id, Instant startAt, Instant endAt, AppointmentStatus status,
                                  AppointmentSource source, String serviceName, String professionalName,
                                  int priceCents, boolean countsAsAbsence) {}

    public record PaymentData(UUID appointmentId, Instant serviceAt, int paidCents, PaymentMethod method,
                              Instant recordedAt) {}

    /** count: contador de faltas do cadastro. appointments: os agendamentos que contaram como falta. */
    public record Absences(int count, List<AppointmentData> appointments) {}

    public record ContactData(Instant contactedAt, String note) {}

    public record ReactivationData(boolean optOut, Instant optOutAt, List<ContactData> contacts) {}

    /** Tudo o que o estabelecimento guarda sobre o cliente. Nunca leva código, token, hash nem dado de outro tenant. */
    public record Export(Instant exportedAt, CustomerData customer, List<ConsentView> consents,
                         List<AppointmentData> appointments, List<PaymentData> payments, Absences absences,
                         ReactivationData reactivation) {}

    public record AnonymizeRequest(String reason) {}

    public record AnonymizeResult(UUID customerId, Instant anonymizedAt, int cancelledAppointments) {}

    public record MarketingRequest(Boolean granted) {}

    private final CustomerRepository customers;
    private final CustomerService customerService;
    private final AppointmentRepository appointments;
    private final PaymentRepository payments;
    private final ReactivationContactRepository contacts;
    private final CatalogItemRepository catalogItems;
    private final ProfessionalRepository professionals;
    private final ConsentService consents;
    private final AuditService audit;
    private final GoogleCalendarClient googleCalendar;
    private final EntityManager em;
    private final Clock clock;

    public CustomerPrivacyService(CustomerRepository customers, CustomerService customerService,
                                  AppointmentRepository appointments, PaymentRepository payments,
                                  ReactivationContactRepository contacts, CatalogItemRepository catalogItems,
                                  ProfessionalRepository professionals, ConsentService consents, AuditService audit,
                                  GoogleCalendarClient googleCalendar, EntityManager em, Clock clock) {
        this.customers = customers;
        this.customerService = customerService;
        this.appointments = appointments;
        this.payments = payments;
        this.contacts = contacts;
        this.catalogItems = catalogItems;
        this.professionals = professionals;
        this.consents = consents;
        this.audit = audit;
        this.googleCalendar = googleCalendar;
        this.em = em;
        this.clock = clock;
    }

    /** Dono ou gerente. A exportação fica registrada na auditoria (por isso a transação grava). */
    @Transactional
    public Export export(UUID customerId) {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER);
        Customer c = customerService.require(customerId);

        List<Appointment> history = appointments.customerHistory(customerId, null, Pageable.unpaged());
        Map<UUID, String> services = catalogItems.findAllById(history.stream().map(Appointment::getServiceId).distinct().toList())
                .stream().collect(Collectors.toMap(CatalogItem::getId, CatalogItem::getName));
        Map<UUID, String> pros = professionals.findAllById(history.stream().map(Appointment::getProfessionalId).distinct().toList())
                .stream().collect(Collectors.toMap(Professional::getId, Professional::getDisplayName));
        List<AppointmentData> all = history.stream().map(a -> new AppointmentData(a.getId(), a.getStartAt(), a.getEndAt(),
                a.getStatus(), a.getSource(), services.get(a.getServiceId()), pros.get(a.getProfessionalId()),
                a.getPriceCents(), a.isCountsAsAbsence())).toList();

        Export export = new Export(clock.instant(),
                new CustomerData(c.getId(), c.getName(), c.getPhone(), c.getEmail(), c.getPhoneVerifiedAt(),
                        c.getCreatedAt(), c.getAnonymizedAt()),
                consents.status(customerId).history(),
                all,
                payments.findByCustomerIdAndSupersededAtIsNullOrderByServiceAtDesc(customerId).stream()
                        .map(p -> new PaymentData(p.getAppointmentId(), p.getServiceAt(), p.getPaidCents(), p.getMethod(),
                                p.getRecordedAt())).toList(),
                new Absences(c.getAbsenceCount(), all.stream().filter(AppointmentData::countsAsAbsence).toList()),
                new ReactivationData(c.getReactivationOptOutAt() != null, c.getReactivationOptOutAt(),
                        contacts.findByCustomerIdOrderByContactedAtDesc(customerId).stream()
                                .map(rc -> new ContactData(rc.getContactedAt(), rc.getNote())).toList()));
        audit.record(AuditEvent.Action.CUSTOMER_EXPORTED, customerId, null);
        return export;
    }

    /**
     * Exclusão a pedido, só pelo dono. Financeiro e comissão precisam do histórico, então nada é apagado dos
     * lançamentos: o cadastro perde nome, telefone e e-mail e os textos livres ligados ao cliente são removidos.
     * Agendamentos futuros são cancelados sem avisar o cliente (ele pediu para não ser mais contatado).
     */
    @Transactional
    public AnonymizeResult anonymize(UUID customerId, String reason) {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER);
        Customer c = customerService.require(customerId);
        if (c.getAnonymizedAt() != null) throw ApiException.conflict("Este cliente já foi excluído");
        String cleanReason = reason == null || reason.isBlank() ? null : reason.trim();
        if (cleanReason != null && cleanReason.length() > 500) {
            throw ApiException.badRequest("O motivo aceita no máximo 500 caracteres");
        }
        Instant now = clock.instant();

        List<Appointment> upcoming = appointments.findByCustomerIdAndStatusInAndEndAtAfter(customerId,
                List.of(AppointmentStatus.HOLD, AppointmentStatus.CONFIRMED), now);
        for (Appointment a : upcoming) {
            if (a.getStatus() == AppointmentStatus.HOLD) {
                appointments.delete(a); // reserva não confirmada some, como as vencidas
            } else {
                a.cancel(now, false);
                appointments.save(a);
                googleCalendar.cancelEvent(a.getProfessionalId(), a.getGoogleEventId());
            }
        }
        appointments.flush();

        // Mensagens na fila deixam de ser enviadas; o texto das já enviadas (inclusive avisos à equipe) leva o nome.
        em.createNativeQuery("""
                UPDATE notifications
                SET message = 'Conteúdo removido: cliente excluído', template_parameters = NULL,
                    status = CASE WHEN status = 'PENDING' THEN 'CANCELLED' ELSE status END
                WHERE recipient_customer_id = :id
                   OR appointment_id IN (SELECT a.id FROM appointments a WHERE a.customer_id = :id)
                """).setParameter("id", customerId).executeUpdate();
        em.createNativeQuery("UPDATE reactivation_contacts SET note = NULL WHERE customer_id = :id")
                .setParameter("id", customerId).executeUpdate();
        if (c.getPhone() != null) {
            em.createNativeQuery("DELETE FROM verification_codes WHERE phone = :phone")
                    .setParameter("phone", c.getPhone()).executeUpdate();
            em.createNativeQuery("DELETE FROM bot_sessions WHERE phone = :phone")
                    .setParameter("phone", c.getPhone()).executeUpdate();
        }

        consents.revokeAll(customerId, me.subjectId());
        c.anonymize(now);
        customers.saveAndFlush(c);
        audit.record(AuditEvent.Action.CUSTOMER_ANONYMIZED, customerId,
                "agendamentos cancelados=" + upcoming.size() + (cleanReason == null ? "" : " motivo=" + cleanReason));
        return new AnonymizeResult(customerId, now, upcoming.size());
    }

    /** Situação dos consentimentos, para a ficha do cliente. Profissional só vê quem já atendeu. */
    @Transactional(readOnly = true)
    public ConsentStatus consents(UUID customerId) {
        return consents.status(customerService.requireVisible(customerId).getId());
    }

    /**
     * Marketing pelo painel (o cliente pediu no balcão). Qualquer um da equipe registra a revogação;
     * só dono ou gerente registra o consentimento, a mesma regra do opt-out de reativação.
     */
    @Transactional
    public ConsentStatus setMarketing(UUID customerId, Boolean granted) {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        customerService.requireVisible(customerId);
        if (granted == null) throw ApiException.badRequest("Informe granted (true ou false)");
        if (granted) {
            if (me.role() == Role.PROFESSIONAL) {
                throw ApiException.forbidden("Só o dono ou o gerente pode registrar consentimento de marketing");
            }
            consents.grant(customerId, ConsentType.MARKETING, AppointmentSource.PANEL, me.subjectId());
        } else {
            consents.revoke(customerId, ConsentType.MARKETING, AppointmentSource.PANEL, me.subjectId());
        }
        return consents.status(customerId);
    }
}
