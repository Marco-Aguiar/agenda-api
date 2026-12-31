package com.agenda_api.scheduling;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Tudo que o cálculo de disponibilidade precisa saber de um profissional para um serviço.
 * A duração e o preço vêm de professional_services; bufferMin e slotStepMin vêm de professionals.
 */
public record ProfessionalAgenda(
        UUID professionalId,
        ZoneId zone,
        int durationMin,
        int bufferMin,
        int slotStepMin,
        List<WorkWindow> windows,
        List<ScheduleException> exceptions,
        List<BookedPeriod> booked) {

    /** weekday: 0 = domingo ... 6 = sábado. Minutos desde 00:00 no fuso do estabelecimento. */
    public record WorkWindow(int weekday, int startMin, int endMin) {}

    public enum ExceptionKind { OFF, WORK }

    /**
     * OFF sem minutos = folga o dia todo; OFF com minutos = folga parcial.
     * WORK com minutos = trabalha neste dia só nesse horário; WORK sem minutos = trabalha no horário
     * padrão do dia da semana (usado para trabalhar em feriado nacional).
     */
    public record ScheduleException(LocalDate day, ExceptionKind kind, Integer startMin, Integer endMin) {}

    /**
     * end já inclui o intervalo (buffer) depois do atendimento, igual a appointments.end_at.
     * pending = reserva ainda não confirmada (hold dentro do prazo).
     */
    public record BookedPeriod(Instant start, Instant end, boolean pending) {
        public BookedPeriod(Instant start, Instant end) {
            this(start, end, false);
        }
    }
}
