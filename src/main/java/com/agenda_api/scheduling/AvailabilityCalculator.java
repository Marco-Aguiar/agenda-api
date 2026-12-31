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
import java.util.SortedSet;
import java.util.TreeSet;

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
            for (int s : gridMinutes(a, day)) {
                Instant start = at(day, s, a.zone());
                if (start.isBefore(earliest)) continue;
                if (start.isAfter(latest)) return result;
                if (isFree(a, start)) {
                    result.add(start);
                    if (result.size() == limit) return result;
                }
            }
        }
        return result;
    }

    /** Inícios da grade no dia (minutos desde 00:00) em que o serviço cabe no expediente, livres ou não. */
    static List<Integer> gridMinutes(ProfessionalAgenda a, LocalDate day) {
        List<Integer> minutes = new ArrayList<>();
        for (int[] w : workIntervals(a, day)) {
            addGrid(minutes, a, w[0], w[1], w[2]);
        }
        return minutes;
    }

    /**
     * Linhas do calendário: todos os inícios que o profissional pode ter nos dias pedidos, sem considerar
     * folga, feriado nem ocupação. Assim um dia de folga mostra os mesmos horários, indisponíveis.
     */
    public static SortedSet<Integer> calendarMinutes(ProfessionalAgenda a, LocalDate from, LocalDate to) {
        List<Integer> minutes = new ArrayList<>();
        for (WorkWindow w : a.windows()) addGrid(minutes, a, w.startMin(), w.endMin(), w.startMin());
        for (ScheduleException e : a.exceptions()) {
            if (e.kind() == ExceptionKind.WORK && e.startMin() != null
                    && !e.day().isBefore(from) && !e.day().isAfter(to)) {
                addGrid(minutes, a, e.startMin(), e.endMin(), e.startMin());
            }
        }
        return new TreeSet<>(minutes);
    }

    private static void addGrid(List<Integer> out, ProfessionalAgenda a, int from, int to, int anchor) {
        int step = a.slotStepMin();
        // Primeiro ponto da grade (ancorada no início original da janela) dentro deste trecho.
        for (int s = anchor + Math.ceilDiv(from - anchor, step) * step; s + a.durationMin() <= to; s += step) {
            out.add(s);
        }
    }

    /** Em ordem de precedência: entre vários profissionais vale o menor. */
    public enum SlotStatus { FREE, PENDING, BOOKED, UNAVAILABLE }

    /**
     * Situação de um início para este profissional. Passado, antecedência e expediente vêm antes da
     * ocupação. Conflito com um confirmado é BOOKED; só com reservas pendentes, PENDING.
     */
    public static SlotStatus status(ProfessionalAgenda a, LocalDate day, int minute, Instant now) {
        Instant start = at(day, minute, a.zone());
        if (start.isBefore(now.plus(MIN_NOTICE)) || start.isAfter(now.plus(MAX_AHEAD))
                || !gridMinutes(a, day).contains(minute)) {
            return SlotStatus.UNAVAILABLE;
        }
        List<BookedPeriod> conflicts = conflicts(a, start);
        if (conflicts.isEmpty()) return SlotStatus.FREE;
        return conflicts.stream().allMatch(BookedPeriod::pending) ? SlotStatus.PENDING : SlotStatus.BOOKED;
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
        return conflicts(a, start).isEmpty();
    }

    private static List<BookedPeriod> conflicts(ProfessionalAgenda a, Instant start) {
        Instant end = start.plus(Duration.ofMinutes(a.durationMin() + a.bufferMin()));
        return a.booked().stream().filter(b -> start.isBefore(b.end()) && end.isAfter(b.start())).toList();
    }

    public static Instant at(LocalDate day, int minuteOfDay, ZoneId zone) {
        return ZonedDateTime.of(day, LocalTime.MIDNIGHT, zone).plusMinutes(minuteOfDay).toInstant();
    }
}