package com.agenda_api.appointment;

import com.agenda_api.common.Heartbeat;
import com.agenda_api.common.tenant.TenantLookup;
import com.agenda_api.common.tenant.TenantRunner;
import com.agenda_api.notification.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tarefas periódicas, executadas para cada estabelecimento: expirar reservas, concluir atendimentos esquecidos,
 * enfileirar lembretes e enviar o que está pendente. Pensado para UMA instância da API; com várias, use um
 * bloqueio distribuído (por exemplo ShedLock) para não duplicar envios.
 */
@Component
public class BackgroundJobs {

    private static final Logger log = LoggerFactory.getLogger(BackgroundJobs.class);

    private final TenantLookup lookup;
    private final TenantRunner runner;
    private final AppointmentService appointments;
    private final ReminderService reminders;
    private final NotificationService notifications;
    private final Heartbeat heartbeat;

    public BackgroundJobs(TenantLookup lookup, TenantRunner runner, AppointmentService appointments,
                          ReminderService reminders, NotificationService notifications, Heartbeat heartbeat) {
        this.lookup = lookup;
        this.runner = runner;
        this.appointments = appointments;
        this.reminders = reminders;
        this.notifications = notifications;
        this.heartbeat = heartbeat;
    }

    @Scheduled(fixedDelayString = "${agenda.jobs.interval-ms:30000}", initialDelayString = "${agenda.jobs.initial-delay-ms:20000}")
    public void tick() {
        AtomicBoolean failed = new AtomicBoolean();
        for (UUID tenantId : lookup.allTenantIds()) {
            runner.runAs(tenantId, () -> {
                try {
                    appointments.expireHolds();
                    appointments.autoComplete();
                    reminders.enqueueDue();
                    notifications.dispatchPending();
                } catch (RuntimeException e) {
                    log.error("Falha nos jobs do estabelecimento {}", tenantId, e);
                    failed.set(true);
                }
            });
        }
        // Rodada com falha não pinga: o monitor externo alerta pela ausência.
        if (!failed.get()) heartbeat.jobsOk();
    }
}
