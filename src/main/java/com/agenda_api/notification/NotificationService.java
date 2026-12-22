package com.agenda_api.notification;

import com.agenda_api.auth.Role;
import com.agenda_api.auth.UserAccount;
import com.agenda_api.auth.UserRepository;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.customer.Customer;
import com.agenda_api.customer.CustomerRepository;
import com.agenda_api.professional.ProfessionalRepository;
import com.agenda_api.tenant.TenantService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final int MAX_ATTEMPTS = 3;

    private final NotificationRepository notifications;
    private final UserRepository users;
    private final ProfessionalRepository professionals;
    private final CustomerRepository customers;
    private final TenantService tenants;
    private final WhatsAppClient whatsApp;
    private final EmailSender email;
    private final Clock clock;

    public NotificationService(NotificationRepository notifications, UserRepository users,
                               ProfessionalRepository professionals, CustomerRepository customers,
                               TenantService tenants, WhatsAppClient whatsApp, EmailSender email, Clock clock) {
        this.notifications = notifications;
        this.users = users;
        this.professionals = professionals;
        this.customers = customers;
        this.tenants = tenants;
        this.whatsApp = whatsApp;
        this.email = email;
        this.clock = clock;
    }

    /** Mensagem de WhatsApp para um cliente. */
    @Transactional
    public void toCustomer(UUID customerId, String type, UUID appointmentId, String message) {
        notifications.save(new Notification(TenantContext.require(), type, NotificationChannel.WHATSAPP, appointmentId,
                customerId, null, message, clock.instant()));
    }

    /**
     * Avisa o profissional do atendimento e todos os donos: painel (sino), e-mail e, se tiverem celular,
     * WhatsApp.
     */
    @Transactional
    public void toStaff(UUID professionalId, UUID appointmentId, String type, String message) {
        Map<UUID, UserAccount> recipients = new LinkedHashMap<>();
        professionals.findById(professionalId).flatMap(p -> users.findById(p.getUserId()))
                .ifPresent(u -> recipients.put(u.getId(), u));
        users.findByRoleAndActiveTrue(Role.OWNER).forEach(u -> recipients.put(u.getId(), u));

        UUID tenantId = TenantContext.require();
        Instant now = clock.instant();
        List<Notification> batch = new ArrayList<>();
        for (UserAccount u : recipients.values()) {
            batch.add(new Notification(tenantId, type, NotificationChannel.PANEL, appointmentId, null, u.getId(), message, now));
            batch.add(new Notification(tenantId, type, NotificationChannel.EMAIL, appointmentId, null, u.getId(), message, now));
            if (u.getPhone() != null) {
                batch.add(new Notification(tenantId, type, NotificationChannel.WHATSAPP, appointmentId, null, u.getId(), message, now));
            }
        }
        notifications.saveAll(batch);
    }

    @Transactional(readOnly = true)
    public boolean alreadyQueued(UUID appointmentId, String type) {
        return notifications.existsByAppointmentIdAndType(appointmentId, type);
    }

    /** Envia o que está pendente. Chamado pelo job em segundo plano. */
    @Transactional
    public int dispatchPending() {
        Instant now = clock.instant();
        List<Notification> due = notifications
                .findTop50ByStatusAndScheduledForLessThanEqualOrderByScheduledForAsc(NotificationStatus.PENDING, now);
        for (Notification n : due) {
            try {
                deliver(n);
                n.markSent(now);
            } catch (RuntimeException e) {
                log.warn("Falha ao enviar notificação {} ({}): {}", n.getId(), n.getChannel(), e.getMessage());
                n.markFailedAttempt(MAX_ATTEMPTS);
            }
        }
        return due.size();
    }

    @Transactional(readOnly = true)
    public List<Notification> panelFor(UUID userId) {
        return notifications.findTop50ByRecipientUserIdAndChannelOrderByCreatedAtDesc(userId, NotificationChannel.PANEL);
    }

    @Transactional
    public void markRead(UUID userId, UUID notificationId) {
        notifications.findById(notificationId)
                .filter(n -> userId.equals(n.getRecipientUserId()))
                .ifPresent(n -> n.markRead(clock.instant()));
    }

    private void deliver(Notification n) {
        switch (n.getChannel()) {
            case PANEL -> { /* o sino lê direto da tabela */ }
            case EMAIL -> {
                UserAccount user = users.findById(n.getRecipientUserId()).orElseThrow();
                email.send(user.getEmail(), "Agenda: " + n.getType(), n.getMessage());
            }
            case WHATSAPP -> {
                String phone = n.getRecipientCustomerId() != null
                        ? customers.findById(n.getRecipientCustomerId()).map(Customer::getPhone).orElse(null)
                        : users.findById(n.getRecipientUserId()).map(UserAccount::getPhone).orElse(null);
                if (phone == null) throw new IllegalStateException("Destinatário sem celular");
                whatsApp.sendText(tenants.current().getWhatsappPhoneId(), phone, n.getMessage());
            }
        }
    }
}
