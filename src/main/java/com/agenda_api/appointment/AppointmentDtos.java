package com.agenda_api.appointment;

import java.time.Instant;
import java.util.UUID;

public final class AppointmentDtos {

    private AppointmentDtos() {}

    /** Visão do painel (dono e profissional). */
    public record AppointmentView(UUID id, AppointmentStatus status, Instant startAt, Instant endAt,
                                  UUID professionalId, String professionalName, UUID customerId, String customerName,
                                  String customerPhone, UUID serviceId, String serviceName, int priceCents,
                                  boolean countsAsAbsence, AppointmentSource source) {}

    /** Visão do cliente (link público e bot). */
    public record PublicAppointmentView(UUID id, AppointmentStatus status, Instant startAt, Instant endAt,
                                        UUID professionalId, String professionalName, UUID serviceId,
                                        String serviceName, int priceCents) {}

    public record CancelResult(boolean countedAsAbsence) {}
}
