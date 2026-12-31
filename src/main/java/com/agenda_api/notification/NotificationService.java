package com.agenda_api.notification;

import com.agenda_api.common.LogMask;
import com.agenda_api.auth.Role;
import com.agenda_api.auth.UserAccount;
import com.agenda_api.auth.UserRepository;
import com.agenda_api.common.Json;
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
    private final WhatsAppTemplateConfig templates;

    public NotificationService(NotificationRepository notifications, UserRepository users,
                               ProfessionalRepository professionals, CustomerRepository customers,
                               TenantService tenants, WhatsAppClient whatsApp, EmailSender email, Clock clock,
                               WhatsAppTemplateConfig templates) {
        this.notifications = notifications;
        this.users = users;
        this.professionals = professionals;
        this.customers = customers;
        this.tenants = tenants;
        this.whatsApp = whatsApp;
        this.email = email;
        this.clock = clock;
        this.templates = templates;
    }

    /** Mensagem proativa de WhatsApp para um cliente, sempre por template aprovado. */
    @Transactional
    public void toCustomerTemplate(UUID customerId, String type, UUID appointmentId, String message,
                                   String templateKey, List<String> parameters) {
        notifications.save(new Notification(
                TenantContext.require(),
                type,
                NotificationChannel.WHATSAPP,
                appointmentId,
                customerId,
                null,
                message,
                clock.instant(),
                templates.templateName(templateKey),
                templates.language(),
                parametersJson(parameters),
                false));
    }

    /**
     * Código de verificação por template de autenticação aprovado na Meta.
     * O texto livre fica só como registro interno; o envio usa o template.
     */
    @Transactional
    public void verificationCodeToCustomer(UUID customerId, UUID appointmentId, String code) {
        notifications.save(new Notification(
                TenantContext.require(),
                "VERIFICATION_CODE",
                NotificationChannel.WHATSAPP,
                appointmentId,
                customerId,
                null,
                MessageTemplates.verificationCode(code),
                clock.instant(),
                templates.templateName(WhatsAppTemplateConfig.VERIFICATION_CODE),
                templates.language(),
                parametersJson(List.of(code)),
                true));
    }

    /**
     * Avisa o profissional do atendimento e todos os donos: painel (sino), e-mail e, se tiverem celular,
     * WhatsApp.
     */
    @Transactional
    public void toStaffTemplate(UUID professionalId, UUID appointmentId, String type, String message,
                                String templateKey, List<String> parameters) {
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
                batch.add(new Notification(
                        tenantId, type, NotificationChannel.WHATSAPP, appointmentId, null, u.getId(), message, now,
                        templates.templateName(templateKey), templates.language(), parametersJson(parameters), false));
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
                log.warn("Falha ao enviar notificação {} ({}): {}", n.getId(), n.getChannel(), LogMask.scrub(e.getMessage()));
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

    private static String parametersJson(List<String> parameters) {
        List<String> safe = parameters == null ? List.of() : parameters;
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < safe.size(); i++) {
            if (i > 0) json.append(',');
            json.append('"').append(Json.escape(safe.get(i) == null ? "" : safe.get(i))).append('"');
        }
        return json.append(']').toString();
    }

    private static List<String> templateParameters(Notification n) {
        if (n.getTemplateParameters() == null || n.getTemplateParameters().isBlank()) {
            return List.of();
        }
        Object parsed = Json.parse(n.getTemplateParameters());
        if (!(parsed instanceof List<?> values)) {
            throw new IllegalStateException("Parâmetros de template inválidos");
        }
        return values.stream().map(String::valueOf).toList();
    }

    private void deliver(Notification n) {
        switch (n.getChannel()) {
            case PANEL -> { /* o sino lê direto da tabela */ }
            case EMAIL -> {
                if (n.getRecipientUserId() == null) {
                    throw new IllegalStateException("Notificação de e-mail sem destinatário");
                }
                UserAccount user = users.findById(n.getRecipientUserId()).orElseThrow();
                email.send(user.getEmail(), "Agenda: " + n.getType(), n.getMessage());
            }
            case WHATSAPP -> {
                String phone;
                if (n.getRecipientCustomerId() != null) {
                    phone = customers.findById(n.getRecipientCustomerId()).map(Customer::getPhone).orElse(null);
                } else if (n.getRecipientUserId() != null) {
                    phone = users.findById(n.getRecipientUserId()).map(UserAccount::getPhone).orElse(null);
                } else {
                    throw new IllegalStateException("Notificação de WhatsApp sem destinatário");
                }
                if (phone == null) throw new IllegalStateException("Destinatário sem celular");
                String phoneNumberId = tenants.current().getWhatsappPhoneId();
                if (n.getTemplateName() != null && !n.getTemplateName().isBlank()) {
                    whatsApp.sendTemplate(
                            phoneNumberId,
                            phone,
                            n.getTemplateName(),
                            n.getTemplateLanguage(),
                            templateParameters(n),
                            n.isTemplateAuthentication());
                } else {
                    throw new IllegalStateException("Notificação de WhatsApp sem template: " + n.getType());
                }
            }
        }
    }
}