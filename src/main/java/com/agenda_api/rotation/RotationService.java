package com.agenda_api.rotation;

import com.agenda_api.appointment.Appointment;
import com.agenda_api.appointment.AppointmentRepository;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.professional.AgendaSourceService;
import com.agenda_api.professional.Professional;
import com.agenda_api.professional.ProfessionalRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Rodízio justo para cliente sem profissional preferido.
 *
 * Fila: menor (crédito de entrada + vezes confirmadas + reservas de rodízio ainda pendentes) primeiro;
 * no empate, quem está há mais tempo sem receber. Quem não pode atender o horário é pulado sem perder
 * o lugar. O contador só avança quando o agendamento sem preferência é confirmado, e nunca volta:
 * cancelar ou remarcar não devolve a vez. Agendamento com profissional escolhido não passa por aqui.
 */
@Service
public class RotationService {

    /** Uma linha da fila. next = primeiro entre os que recebem (ativos e com fonte da agenda definida). */
    public record QueueItem(int position, UUID professionalId, String professionalName, boolean active, int turns,
                            int entryCredit, int pendingHolds, Instant lastTurnAt, boolean next, boolean eligible) {}

    private final RotationRepository entries;
    private final ProfessionalRepository professionals;
    private final AppointmentRepository appointments;
    private final AgendaSourceService agendaSources;
    private final Clock clock;

    public RotationService(RotationRepository entries, ProfessionalRepository professionals,
                           AppointmentRepository appointments, AgendaSourceService agendaSources, Clock clock) {
        this.agendaSources = agendaSources;
        this.entries = entries;
        this.professionals = professionals;
        this.appointments = appointments;
        this.clock = clock;
    }

    /** Trava a fila do estabelecimento até o fim da transação. Chame antes de ler a ordem para escolher. */
    @Transactional
    public void lock() {
        entries.lock(TenantContext.require().toString());
    }

    /** Ordem da fila para os profissionais informados, do próximo ao último. */
    @Transactional(readOnly = true)
    public List<UUID> order(Collection<UUID> professionalIds) {
        Map<UUID, RotationEntry> byId = entries.findAllById(professionalIds).stream()
                .collect(Collectors.toMap(RotationEntry::getProfessionalId, e -> e));
        Map<UUID, Integer> holds = pendingHolds();
        int floor = byId.values().stream().mapToInt(RotationEntry::load).min().orElse(0);
        Instant now = clock.instant();
        // Sem linha na fila (não deveria acontecer): tratado como quem acabou de entrar.
        Comparator<UUID> byLoad = Comparator.comparingInt(id ->
                (byId.containsKey(id) ? byId.get(id).load() : floor) + holds.getOrDefault(id, 0));
        Comparator<UUID> byWait = Comparator.comparing(
                id -> byId.containsKey(id) ? byId.get(id).getLastTurnAt() : now,
                Comparator.nullsFirst(Comparator.naturalOrder()));
        return professionalIds.stream().distinct()
                .sorted(byLoad.thenComparing(byWait).thenComparing(Comparator.naturalOrder())).toList();
    }

    /** Agendamento sem preferência foi confirmado: avança o contador do profissional, uma única vez. */
    @Transactional
    public void countTurn(Appointment appointment) {
        if (!appointment.isViaRotation() || appointment.getRotationCountedAt() != null) return;
        Instant now = clock.instant();
        entry(appointment.getProfessionalId()).countTurn(now);
        appointment.markRotationCounted(now);
    }

    /**
     * Profissional novo ou reativado: entra no nível de quem menos recebeu entre os ativos e atrás de
     * quem está empatado nesse nível. Não fica devendo o passado inteiro nem passa na frente de todos.
     */
    @Transactional
    public void enter(UUID professionalId) {
        lock();
        List<UUID> others = professionals.findByActiveTrueOrderByDisplayNameAsc().stream().map(Professional::getId)
                .filter(id -> !id.equals(professionalId)).toList();
        int floor = entries.findAllById(others).stream().mapToInt(RotationEntry::load).min().orElse(0);
        entry(professionalId).enterAt(floor, clock.instant());
    }

    /** Fila atual para o dono e o gerente: quem recebe na ordem do rodízio, depois inativos e sem fonte da agenda. */
    @Transactional(readOnly = true)
    public List<QueueItem> queue() {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER);
        List<Professional> all = professionals.findAllByOrderByDisplayNameAsc();
        Map<UUID, Professional> byId = all.stream().collect(Collectors.toMap(Professional::getId, p -> p));
        Map<UUID, RotationEntry> entryById = entries.findAll().stream()
                .collect(Collectors.toMap(RotationEntry::getProfessionalId, e -> e));
        Map<UUID, Integer> holds = pendingHolds();

        java.util.Set<UUID> eligible = agendaSources.eligibleIds();
        java.util.function.Predicate<Professional> receives = p -> p.isActive() && eligible.contains(p.getId());
        List<UUID> ordered = new ArrayList<>(order(all.stream().filter(receives).map(Professional::getId).toList()));
        all.stream().filter(receives.negate()).map(Professional::getId).forEach(ordered::add);

        List<QueueItem> out = new ArrayList<>();
        for (UUID id : ordered) {
            Professional p = byId.get(id);
            RotationEntry e = entryById.get(id);
            out.add(new QueueItem(out.size() + 1, id, p.getDisplayName(), p.isActive(), e == null ? 0 : e.getTurns(),
                    e == null ? 0 : e.getEntryCredit(), holds.getOrDefault(id, 0), e == null ? null : e.getLastTurnAt(),
                    out.isEmpty() && receives.test(p), eligible.contains(id)));
        }
        return out;
    }

    private RotationEntry entry(UUID professionalId) {
        return entries.findById(professionalId)
                .orElseGet(() -> entries.save(new RotationEntry(TenantContext.require(), professionalId)));
    }

    private Map<UUID, Integer> pendingHolds() {
        Map<UUID, Integer> holds = new HashMap<>();
        for (Object[] row : appointments.countPendingRotationHolds(clock.instant())) {
            holds.put((UUID) row[0], ((Number) row[1]).intValue());
        }
        return holds;
    }
}
