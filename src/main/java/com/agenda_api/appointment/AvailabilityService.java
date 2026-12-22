package com.agenda_api.appointment;

import com.agenda_api.common.error.ApiException;
import com.agenda_api.professional.Professional;
import com.agenda_api.professional.ProfessionalRepository;
import com.agenda_api.professional.ScheduleExceptionEntity;
import com.agenda_api.professional.ScheduleExceptionRepository;
import com.agenda_api.professional.ServiceOffer;
import com.agenda_api.professional.ServiceOfferRepository;
import com.agenda_api.professional.WorkWindowEntity;
import com.agenda_api.professional.WorkWindowRepository;
import com.agenda_api.scheduling.AvailabilityCalculator;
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
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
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
    private final Clock clock;

    public AvailabilityService(TenantService tenants, ProfessionalRepository professionals, ServiceOfferRepository offers,
                               WorkWindowRepository windows, ScheduleExceptionRepository exceptions,
                               AppointmentRepository appointments, Clock clock) {
        this.tenants = tenants;
        this.professionals = professionals;
        this.offers = offers;
        this.windows = windows;
        this.exceptions = exceptions;
        this.appointments = appointments;
        this.clock = clock;
    }

    /**
     * @param preferredProfessionalId profissional escolhido, ou null para "qualquer disponível"
     * @param requested               início desejado
     */
    @Transactional(readOnly = true)
    public SlotFinder.Result search(UUID itemId, UUID preferredProfessionalId, Instant requested) {
        Tenant tenant = tenants.current();
        List<ProfessionalAgenda> agendas = loadAgendas(tenant, itemId);
        if (agendas.isEmpty()) throw ApiException.conflict("Nenhum profissional atende este serviço no momento");
        if (preferredProfessionalId != null
                && agendas.stream().noneMatch(a -> a.professionalId().equals(preferredProfessionalId))) {
            throw ApiException.badRequest("Este profissional não realiza o serviço escolhido");
        }
        return SlotFinder.search(agendas, preferredProfessionalId, requested, clock.instant());
    }

    @Transactional(readOnly = true)
    public Optional<ServiceOffer> offerFor(UUID professionalId, UUID itemId) {
        return offers.findByProfessionalIdAndServiceId(professionalId, itemId).filter(ServiceOffer::isActive);
    }

    private List<ProfessionalAgenda> loadAgendas(Tenant tenant, UUID itemId) {
        ZoneId zone = ZoneId.of(tenant.getTimezone());
        Instant now = clock.instant();
        Instant rangeFrom = now.minus(Duration.ofDays(1));
        Instant rangeTo = now.plus(AvailabilityCalculator.MAX_AHEAD).plus(Duration.ofDays(2));
        LocalDate dayFrom = rangeFrom.atZone(zone).toLocalDate();
        LocalDate dayTo = rangeTo.atZone(zone).toLocalDate();

        Map<UUID, ServiceOffer> offerByProfessional = offers.findByServiceIdAndActiveTrue(itemId).stream()
                .collect(Collectors.toMap(ServiceOffer::getProfessionalId, o -> o));
        List<Professional> active = professionals.findAllById(offerByProfessional.keySet()).stream()
                .filter(Professional::isActive)
                .sorted(Comparator.comparing(Professional::getDisplayName)).toList();
        if (active.isEmpty()) return List.of();
        List<UUID> ids = active.stream().map(Professional::getId).toList();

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
                        .map(a -> new BookedPeriod(a.getStartAt(), a.getEndAt())).toList())).toList();
    }
}
