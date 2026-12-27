package com.agenda_api.appointment;

import com.agenda_api.catalog.CatalogService;
import com.agenda_api.notification.MessageTemplates;
import com.agenda_api.notification.NotificationService;
import com.agenda_api.notification.ReminderRule;
import com.agenda_api.notification.ReminderRuleRepository;
import com.agenda_api.notification.WhatsAppTemplateConfig;
import com.agenda_api.professional.ProfessionalRepository;
import com.agenda_api.tenant.Tenant;
import com.agenda_api.tenant.TenantService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

/** Enfileira os lembretes que já estão na hora, conforme as regras do dono (minutos antes do atendimento). */
@Service
public class ReminderService {

    private final ReminderRuleRepository rules;
    private final AppointmentRepository appointments;
    private final NotificationService notifications;
    private final ProfessionalRepository professionals;
    private final CatalogService catalog;
    private final TenantService tenants;
    private final Clock clock;

    public ReminderService(ReminderRuleRepository rules, AppointmentRepository appointments,
                           NotificationService notifications, ProfessionalRepository professionals,
                           CatalogService catalog, TenantService tenants, Clock clock) {
        this.rules = rules;
        this.appointments = appointments;
        this.notifications = notifications;
        this.professionals = professionals;
        this.catalog = catalog;
        this.tenants = tenants;
        this.clock = clock;
    }

    @Transactional
    public int enqueueDue() {
        Instant now = clock.instant();
        Tenant tenant = tenants.current();
        ZoneId zone = ZoneId.of(tenant.getTimezone());
        int queued = 0;
        for (ReminderRule rule : rules.findAll()) {
            Duration before = Duration.ofMinutes(rule.getMinutesBefore());
            for (Appointment a : appointments.findConfirmedStartingBetween(now, now.plus(before))) {
                // Agendamentos feitos depois da hora do lembrete não recebem aquele lembrete.
                if (a.getCreatedAt() != null && a.getCreatedAt().isAfter(a.getStartAt().minus(before))) continue;
                String type = "REMINDER_" + rule.getMinutesBefore();
                if (notifications.alreadyQueued(a.getId(), type)) continue;
                String professional = professionals.findById(a.getProfessionalId()).map(p -> p.getDisplayName()).orElse("");
                String serviceName = catalog.require(a.getServiceId()).getName();
                String when = MessageTemplates.when(a.getStartAt(), zone);
                notifications.toCustomerTemplate(a.getCustomerId(), type, a.getId(),
                        MessageTemplates.reminder(tenant.getName(), serviceName, professional, when),
                        WhatsAppTemplateConfig.BOOKING_REMINDER,
                        List.of(tenant.getName(), serviceName, professional, when));
                queued++;
            }
        }
        return queued;
    }
}
