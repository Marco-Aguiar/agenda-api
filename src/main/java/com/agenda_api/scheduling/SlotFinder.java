package com.agenda_api.scheduling;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Responde "este horário está disponível?" e, se não estiver, sugere outros.
 * Regras: sugestões sempre posteriores ao horário pedido; o profissional preferido tem prioridade
 * nos 7 dias seguintes ao pedido e, depois disso (ou se faltarem horários), vale qualquer profissional;
 * em "qualquer disponível", vence o horário livre mais cedo e, no empate, quem tem menos
 * atendimentos no dia.
 */
public final class SlotFinder {

    public static final int SUGGESTIONS = 3;
    /** Janela em que o profissional preferido tem prioridade sobre os demais. */
    public static final Duration PREFERRED_WINDOW = Duration.ofDays(7);

    public record Slot(UUID professionalId, Instant start) {}

    /** exact != null: o horário pedido está livre (com o profissional pedido, se houve). Senão, suggestions. */
    public record Result(Slot exact, List<Slot> suggestions) {
        public boolean available() {
            return exact != null;
        }
    }

    private SlotFinder() {}

    /**
     * @param agendas   profissionais que realizam o serviço, na ordem de desempate final
     * @param preferred profissional escolhido pelo cliente, ou null para "qualquer disponível"
     */
    public static Result search(List<ProfessionalAgenda> agendas, UUID preferred, Instant requested, Instant now) {
        List<Slot> found = new ArrayList<>();
        if (preferred == null) {
            found.addAll(earliestAcross(agendas, requested, now, SUGGESTIONS));
        } else {
            Instant priorityEnd = requested.plus(PREFERRED_WINDOW);
            agendas.stream().filter(a -> a.professionalId().equals(preferred)).findFirst().ifPresent(p ->
                    AvailabilityCalculator.availableStarts(p, requested, now, SUGGESTIONS).stream()
                            .filter(s -> s.isBefore(priorityEnd))
                            .forEach(s -> found.add(new Slot(p.professionalId(), s))));
            if (found.size() < SUGGESTIONS) {
                for (Slot s : earliestAcross(agendas, requested, now, SUGGESTIONS * 2)) {
                    if (found.size() == SUGGESTIONS) break;
                    if (found.stream().noneMatch(f -> f.start().equals(s.start()))) found.add(s);
                }
            }
        }
        Slot first = found.isEmpty() ? null : found.get(0);
        boolean exact = first != null && first.start().equals(requested)
                && (preferred == null || first.professionalId().equals(preferred));
        return exact ? new Result(first, List.of()) : new Result(null, List.copyOf(found));
    }

    /** Os primeiros horários distintos entre todos os profissionais, com desempate por carga do dia. */
    private static List<Slot> earliestAcross(List<ProfessionalAgenda> agendas, Instant from, Instant now, int limit) {
        Map<Instant, List<ProfessionalAgenda>> byStart = new TreeMap<>();
        for (ProfessionalAgenda a : agendas) {
            for (Instant s : AvailabilityCalculator.availableStarts(a, from, now, limit)) {
                byStart.computeIfAbsent(s, k -> new ArrayList<>()).add(a);
            }
        }
        List<Slot> out = new ArrayList<>();
        for (Map.Entry<Instant, List<ProfessionalAgenda>> e : byStart.entrySet()) {
            if (out.size() == limit) break;
            ProfessionalAgenda pick = e.getValue().stream()
                    .min(Comparator.comparingLong(a -> bookingsOnDay(a, e.getKey()))).orElseThrow();
            out.add(new Slot(pick.professionalId(), e.getKey()));
        }
        return out;
    }

    private static long bookingsOnDay(ProfessionalAgenda a, Instant start) {
        var day = start.atZone(a.zone()).toLocalDate();
        return a.booked().stream().filter(b -> b.start().atZone(a.zone()).toLocalDate().equals(day)).count();
    }
}
