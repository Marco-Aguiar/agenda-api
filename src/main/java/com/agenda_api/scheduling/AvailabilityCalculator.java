package com.agenda_api.scheduling;

import com.agenda_api.scheduling.ProfessionalAgenda.BookedPeriod;
import com.agenda_api.scheduling.ProfessionalAgenda.ExceptionKind;
import com.agenda_api.scheduling.ProfessionalAgenda.ScheduleException;
import com.agenda_api.scheduling.ProfessionalAgenda.WorkWindow;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Calcula os horários de início livres de um profissional. Sem acesso a banco: recebe tudo pronto. */
public final class AvailabilityCalculator {

    public static final Duration MIN_NOTICE = Duration.ofHours(1);
    public static final Duration MAX_AHEAD = Duration.ofDays(30);

    private AvailabilityCalculator() {}

    /**
     * Inícios livres, em ordem crescente, a partir de {@code from} (inclusive), respeitando a
     * janela de agendamento (mínimo 1 hora, máximo 30 dias a partir de {@code now}).
     * O horário só é válido se o serviço termina dentro da janela de trabalho e o período
     * (duração + intervalo) não encosta em nenhum agendamento ativo.
     */
    public static List<Instant> availableStarts(ProfessionalAgenda a, Instant from, Instant now, int limit) {
        Instant earliest = from.isAfter(now.plus(MIN_NOTICE)) ? from : now.plus(MIN_NOTICE);
        Instant latest = now.plus(MAX_AHEAD);
        List<Instant> result = new ArrayList<>();

        LocalDate day = earliest.atZone(a.zone()).toLocalDate();
        LocalDate lastDay = latest.atZone(a.zone()).toLocalDate();
        for (; !day.isAfter(lastDay); day = day.plusDays(1)) {
            for (int[] w : workIntervals(a, day)) {
                int step = a.slotStepMin();
                // Primeiro ponto da grade (ancorada no início original da janela) dentro deste trecho.
                int s = w[2] + Math.ceilDiv(w[0] - w[2], step) * step;
                for (; s + a.durationMin() <= w[1]; s += step) {
                    Instant start = at(day, s, a.zone());
                    if (start.isBefore(earliest)) continue;
                    if (start.isAfter(latest)) return result;
                    if (isFree(a, start)) {
                        result.add(start);
                        if (result.size() == limit) return result;
                    }
                }
            }
        }
        return result;
    }

    /** Trechos de trabalho do dia como {início, fim, âncora da grade}, em minutos, ordenados. */
    static List<int[]> workIntervals(ProfessionalAgenda a, LocalDate day) {
        int weekday = day.getDayOfWeek().getValue() % 7; // ISO: segunda=1 ... domingo=7 -> domingo=0
        List<ScheduleException> today = a.exceptions().stream().filter(e -> e.day().equals(day)).toList();

        List<int[]> intervals = new ArrayList<>();
        List<ScheduleException> special = today.stream()
                .filter(e -> e.kind() == ExceptionKind.WORK && e.startMin() != null).toList();
        boolean markedAsWork = today.stream().anyMatch(e -> e.kind() == ExceptionKind.WORK);
        if (!special.isEmpty()) {
            for (ScheduleException e : special) intervals.add(new int[]{e.startMin(), e.endMin(), e.startMin()});
        } else if (!BrazilHolidays.isNationalHoliday(day) || markedAsWork) {
            // Em feriado nacional só há expediente se o profissional marcou que vai trabalhar.
            for (WorkWindow w : a.windows()) {
                if (w.weekday() == weekday) intervals.add(new int[]{w.startMin(), w.endMin(), w.startMin()});
            }
        }
        for (ScheduleException e : today) {
            if (e.kind() != ExceptionKind.OFF) continue;
            intervals = subtract(intervals, e.startMin() == null ? 0 : e.startMin(), e.endMin() == null ? 1440 : e.endMin());
        }
        intervals.sort(Comparator.comparingInt(i -> i[0]));
        return intervals;
    }

    private static List<int[]> subtract(List<int[]> intervals, int from, int to) {
        List<int[]> out = new ArrayList<>();
        for (int[] i : intervals) {
            if (to <= i[0] || from >= i[1]) {
                out.add(i);
                continue;
            }
            if (from > i[0]) out.add(new int[]{i[0], from, i[2]});
            if (to < i[1]) out.add(new int[]{to, i[1], i[2]});
        }
        return out;
    }

    public enum UnavailableReason { CONFLICT, OUTSIDE_WORK, OFF_GRID }

    /** Por que {@code start} não é um início válido para este profissional/serviço. */
    public static UnavailableReason reason(ProfessionalAgenda a, Instant start) {
        if (!isFree(a, start)) return UnavailableReason.CONFLICT;
        var local = start.atZone(a.zone());
        int minute = local.getHour() * 60 + local.getMinute();
        for (int[] w : workIntervals(a, local.toLocalDate())) {
            if (minute >= w[0] && minute + a.durationMin() <= w[1]) return UnavailableReason.OFF_GRID;
        }
        return UnavailableReason.OUTSIDE_WORK;
    }

    private static boolean isFree(ProfessionalAgenda a, Instant start) {
        Instant end = start.plus(Duration.ofMinutes(a.durationMin() + a.bufferMin()));
        for (BookedPeriod b : a.booked()) {
            if (start.isBefore(b.end()) && end.isAfter(b.start())) return false;
        }
        return true;
    }

    private static Instant at(LocalDate day, int minuteOfDay, ZoneId zone) {
        return ZonedDateTime.of(day, LocalTime.MIDNIGHT, zone).plusMinutes(minuteOfDay).toInstant();
    }
}