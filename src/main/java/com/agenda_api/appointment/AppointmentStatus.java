package com.agenda_api.appointment;

public enum AppointmentStatus {
    /** Reserva temporária (10 min) enquanto o cliente confirma o código. */
    HOLD,
    CONFIRMED,
    COMPLETED,
    NO_SHOW,
    CANCELLED,
    /** Substituído por um novo agendamento (remarcação). */
    RESCHEDULED
}
