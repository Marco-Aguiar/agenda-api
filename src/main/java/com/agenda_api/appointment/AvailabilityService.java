package com.agenda_api.appointment;

import com.agenda_api.common.error.ApiException;
import com.agenda_api.professional.AgendaSourceService;
import com.agenda_api.professional.Professional;
import com.agenda_api.professional.ProfessionalRepository;
import com.agenda_api.professional.ScheduleExceptionEntity;
import com.agenda_api.professional.ScheduleExceptionRepository;
import com.agenda_api.professional.ServiceOffer;
import com.agenda_api.professional.ServiceOfferRepository;
import com.agenda_api.professional.WorkWindowEntity;
import com.agenda_api.professional.WorkWindowRepository;
import com.agenda_api.rotation.RotationService;
import com.agenda_api.scheduling.AvailabilityCalculator;
import com.agenda_api.scheduling.AvailabilityCalculator.SlotStatus;
import com.agenda_api.scheduling.ProfessionalAgenda;
import com.agenda_api.scheduling.ProfessionalAgenda.BookedPeriod;
import com.agenda_api.scheduling.ProfessionalAgenda.ScheduleException;
import com.agenda_api.scheduling.ProfessionalAgenda.WorkWindow;
import com.agenda_api.scheduling.SlotFinder;
import com.agenda_api.tenant.Tenant;
import com.agenda_api.tenant.TenantService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/** Monta as agendas dos profissionais a partir do banco e usa o motor de scheduling para buscar horários. */
@Service
public class AvailabilityService {

    private static final List<AppointmentStatus> BLOCKING = List.of(AppointmentStatus.HOLD, AppointmentStatus.CONFIRMED);

    private final TenantService tenants;
    private final ProfessionalRepository professionals;
    private final ServiceOfferRepository offers;
    private final WorkWindowRepository windows;
    private final ScheduleExceptionRepository exceptions;
    private final AppointmentRepository appointments;
    private final RotationService rotation;
    private final AgendaSourceService agendaSources;
    private final Clock clock;

    public AvailabilityService(TenantService tenants, ProfessionalRepository professionals, ServiceOfferRepository offers,
                               WorkWindowRepository windows, ScheduleExceptionRepository exceptions,
                               AppointmentRepository appointments, RotationService rotation,
                               AgendaSourceService agendaSources, Clock clock) {
        this.rotation = rotation;
        this.agendaSources = agendaSources;
        this.tenants = tenants;
        this.professionals = professionals;
        this.offers = offers;
        this.windows = windows;
        this.exceptions = exceptions;
        this.appointments = appointments;
        this.clock = clock;
    }

    /** Resultado da busca + motivo legível quando o horário pedido não está disponível. */
    public record SearchOutcome(SlotFinder.Result result, String unavailableReason) {}

    @Transactional(readOnly = true)
    public SlotFinder.Result search(UUID itemId, UUID preferredProfessionalId, Instant requested) {
        return searchDetailed(itemId, preferredProfessionalId, requested).result();
    }

    /**
     * @param preferredProfessionalId profissional escolhido, ou null para "qualquer disponível"
     * @param requested               início desejado
     */
    @Transactional(readOnly = true)
    public SearchOutcome searchDetailed(UUID itemId, UUID preferredProfessionalId, Instant requested) {
        return searchDetailed(itemId, preferredProfessionalId, requested, false);
    }

    /**
     * @param staffChoice a equipe escolheu o profissional no painel: vale mesmo sem fonte da agenda definida.
     *                    Nos demais casos (link, bot, rodízio) só entra quem tem fonte da agenda.
     */
    @Transactional(readOnly = true)
    public SearchOutcome searchDetailed(UUID itemId, UUID preferredProfessionalId, Instant requested,
                                        boolean staffChoice) {
        Tenant tenant = tenants.current();
        List<ProfessionalAgenda> agendas = requireAgendas(tenant, itemId, preferredProfessionalId,
                staffChoice ? preferredProfessionalId : null);
        Instant now = clock.instant();
        SlotFinder.Result result = SlotFinder.search(agendas, preferredProfessionalId, requested, now);
        return new SearchOutcome(result, result.available() ? null
                : reason(agendas, preferredProfessionalId, requested, now));
    }

    public record CalendarSlot(String time, Instant startAt, SlotStatus status) {}

    public record CalendarDay(LocalDate date, List<CalendarSlot> slots) {}

    /**
     * Grade de horários de {@code days} dias. As linhas são a união das grades dos profissionais
     * considerados e se repetem em todos os dias. Cada célula leva a melhor situação entre eles.
     */
    @Transactional(readOnly = true)
    public List<CalendarDay> calendar(UUID itemId, UUID preferredProfessionalId, LocalDate from, int days) {
        Tenant tenant = tenants.current();
        List<ProfessionalAgenda> agendas = requireAgendas(tenant, itemId, preferredProfessionalId, null).stream()
                .filter(a -> preferredProfessionalId == null || a.professionalId().equals(preferredProfessionalId))
                .toList();
        LocalDate last = from.plusDays(days - 1);
        SortedSet<Integer> minutes = new TreeSet<>();
        agendas.forEach(a -> minutes.addAll(AvailabilityCalculator.calendarMinutes(a, from, last)));
        ZoneId zone = ZoneId.of(tenant.getTimezone());
        Instant now = clock.instant();
        return from.datesUntil(last.plusDays(1)).map(day -> new CalendarDay(day, minutes.stream()
                .map(m -> new CalendarSlot(LocalTime.ofSecondOfDay(m * 60L).toString(),
                        AvailabilityCalculator.at(day, m, zone),
                        agendas.stream().map(a -> AvailabilityCalculator.status(a, day, m, now))
                                .min(Comparator.naturalOrder()).orElse(SlotStatus.UNAVAILABLE)))
                .toList())).toList();
    }

    private List<ProfessionalAgenda> requireAgendas(Tenant tenant, UUID itemId, UUID preferredProfessionalId,
                                                    UUID staffChosenId) {
        List<ProfessionalAgenda> agendas = loadAgendas(tenant, itemId, staffChosenId);
        if (agendas.isEmpty()) throw ApiException.conflict("Nenhum profissional atende este serviço no momento");
        if (preferredProfessionalId != null
                && agendas.stream().noneMatch(a -> a.professionalId().equals(preferredProfessionalId))) {
            throw ApiException.badRequest("Este profissional não realiza o serviço escolhido");
        }
        return agendas;
    }

    private String reason(List<ProfessionalAgenda> agendas, UUID preferredProfessionalId,
                          Instant requested, Instant now) {
        if (requested.isBefore(now.plus(AvailabilityCalculator.MIN_NOTICE))) {
            return "Horário muito próximo: é preciso pelo menos 1 hora de antecedência";
        }
        if (requested.isAfter(now.plus(AvailabilityCalculator.MAX_AHEAD))) {
            return "Horário muito distante: só é possível agendar com até 30 dias de antecedência";
        }
        List<ProfessionalAgenda> relevant = preferredProfessionalId == null ? agendas
                : agendas.stream().filter(a -> a.professionalId().equals(preferredProfessionalId)).toList();
        var reasons = relevant.stream()
                .map(a -> AvailabilityCalculator.reason(a, requested)).toList();
        if (reasons.contains(AvailabilityCalculator.UnavailableReason.CONFLICT)) {
            return "Esse horário conflita com outro agendamento";
        }
        if (reasons.contains(AvailabilityCalculator.UnavailableReason.OFF_GRID)) {
            int step = relevant.get(0).slotStepMin();
            return "Horário fora da grade de atendimentos (inícios a cada " + step + " minutos)";
        }
        return "Fora do horário de trabalho do profissional nesse dia";
    }

    @Transactional(readOnly = true)
    public Optional<ServiceOffer> offerFor(UUID professionalId, UUID itemId) {
        return offers.findByProfessionalIdAndServiceId(professionalId, itemId).filter(ServiceOffer::isActive);
    }

    private List<ProfessionalAgenda> loadAgendas(Tenant tenant, UUID itemId, UUID staffChosenId) {
        ZoneId zone = ZoneId.of(tenant.getTimezone());
        Instant now = clock.instant();
        Instant rangeFrom = now.minus(Duration.ofDays(1));
        Instant rangeTo = now.plus(AvailabilityCalculator.MAX_AHEAD).plus(Duration.ofDays(2));
        LocalDate dayFrom = rangeFrom.atZone(zone).toLocalDate();
        LocalDate dayTo = rangeTo.atZone(zone).toLocalDate();

        Map<UUID, ServiceOffer> offerByProfessional = offers.findByServiceIdAndActiveTrue(itemId).stream()
                .collect(Collectors.toMap(ServiceOffer::getProfessionalId, o -> o));
        java.util.Set<UUID> eligible = agendaSources.eligibleIds();
        Map<UUID, Professional> activeById = professionals.findAllById(offerByProfessional.keySet()).stream()
                .filter(Professional::isActive)
                .filter(p -> eligible.contains(p.getId()) || p.getId().equals(staffChosenId))
                .collect(Collectors.toMap(Professional::getId, p -> p));
        if (activeById.isEmpty()) return List.of();
        // Ordem do rodízio: em "qualquer disponível", o SlotFinder fica com o primeiro da lista que
        // estiver livre no horário. É a mesma ordem na consulta de horários e na reserva.
        List<UUID> ids = rotation.order(activeById.keySet());
        List<Professional> active = ids.stream().map(activeById::get).toList();

        Map<UUID, List<WorkWindowEntity>> windowsBy = windows.findByProfessionalIdIn(ids).stream()
                .collect(Collectors.groupingBy(WorkWindowEntity::getProfessionalId));
        Map<UUID, List<ScheduleExceptionEntity>> exceptionsBy = exceptions
                .findByProfessionalIdInAndDayBetween(ids, dayFrom, dayTo).stream()
                .collect(Collectors.groupingBy(ScheduleExceptionEntity::getProfessionalId));
        Map<UUID, List<Appointment>> bookedBy = appointments.findOverlapping(ids, BLOCKING, rangeFrom, rangeTo).stream()
                .filter(a -> !(a.getStatus() == AppointmentStatus.HOLD && a.getHoldExpiresAt().isBefore(now)))
                .collect(Collectors.groupingBy(Appointment::getProfessionalId));

        return active.stream().map(p -> new ProfessionalAgenda(
                p.getId(), zone, offerByProfessional.get(p.getId()).getDurationMin(), p.getBufferMin(), p.getSlotStepMin(),
                windowsBy.getOrDefault(p.getId(), List.of()).stream()
                        .map(w -> new WorkWindow(w.getWeekday(), w.getStartMin(), w.getEndMin())).toList(),
                exceptionsBy.getOrDefault(p.getId(), List.of()).stream()
                        .map(e -> new ScheduleException(e.getDay(), e.getKind(), e.getStartMin(), e.getEndMin())).toList(),
                bookedBy.getOrDefault(p.getId(), List.of()).stream()
                        .map(a -> new BookedPeriod(a.getStartAt(), a.getEndAt(),
                                a.getStatus() == AppointmentStatus.HOLD)).toList())).toList();
    }
}