package com.agenda_api.booking;

import com.agenda_api.appointment.Appointment;
import com.agenda_api.appointment.AppointmentDtos.PublicAppointmentView;
import com.agenda_api.appointment.AppointmentService;
import com.agenda_api.appointment.AppointmentViews;
import com.agenda_api.appointment.AvailabilityService;
import com.agenda_api.appointment.BookingService;
import com.agenda_api.appointment.BookingService.HoldResult;
import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.JwtService;
import com.agenda_api.auth.Role;
import com.agenda_api.booking.PublicDtos.AvailabilityResponse;
import com.agenda_api.booking.PublicDtos.ConfirmResponse;
import com.agenda_api.booking.PublicDtos.HoldRequest;
import com.agenda_api.booking.PublicDtos.PublicInfo;
import com.agenda_api.booking.PublicDtos.PublicItem;
import com.agenda_api.booking.PublicDtos.PublicOffer;
import com.agenda_api.booking.PublicDtos.PublicProfessional;
import com.agenda_api.booking.PublicDtos.SlotView;
import com.agenda_api.catalog.CatalogDtos.CatalogItemView;
import com.agenda_api.catalog.CatalogService;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.customer.Customer;
import com.agenda_api.appointment.AppointmentSource;
import com.agenda_api.legal.ConsentService;
import com.agenda_api.legal.ConsentService.ConsentStatus;
import com.agenda_api.legal.ConsentType;
import com.agenda_api.professional.AgendaSourceService;
import com.agenda_api.professional.Professional;
import com.agenda_api.professional.ProfessionalRepository;
import com.agenda_api.professional.ServiceOffer;
import com.agenda_api.professional.ServiceOfferRepository;
import com.agenda_api.scheduling.SlotFinder;
import com.agenda_api.tenant.ReadinessService;
import com.agenda_api.tenant.Tenant;
import com.agenda_api.tenant.TenantService;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Casos de uso do link público de agendamento. */
@Service
public class PublicBookingService {

    private static final Duration CUSTOMER_TOKEN_TTL = com.agenda_api.auth.SessionCookies.CUSTOMER_TTL;

    private static final int MAX_CALENDAR_DAYS = 31;

    private final TenantService tenants;
    private final CatalogService catalog;
    private final ProfessionalRepository professionals;
    private final ServiceOfferRepository offers;
    private final AvailabilityService availability;
    private final BookingService booking;
    private final AppointmentService appointmentService;
    private final AppointmentViews views;
    private final JwtService jwt;
    private final com.agenda_api.customer.CustomerRepository customers;
    private final ConsentService consents;
    private final ReadinessService readiness;
    private final AgendaSourceService agendaSources;
    private final Clock clock;

    public PublicBookingService(TenantService tenants, CatalogService catalog, ProfessionalRepository professionals,
                                ServiceOfferRepository offers, AvailabilityService availability,
                                BookingService booking, AppointmentService appointmentService,
                                AppointmentViews views, JwtService jwt,
                                com.agenda_api.customer.CustomerRepository customers, ConsentService consents,
                                ReadinessService readiness, AgendaSourceService agendaSources, Clock clock) {
        this.clock = clock;
        this.agendaSources = agendaSources;
        this.readiness = readiness;
        this.consents = consents;
        this.customers = customers;
        this.tenants = tenants;
        this.catalog = catalog;
        this.professionals = professionals;
        this.offers = offers;
        this.availability = availability;
        this.booking = booking;
        this.appointmentService = appointmentService;
        this.views = views;
        this.jwt = jwt;
    }

    @Cacheable(value = "publicInfo", key = "T(com.agenda_api.common.tenant.TenantContext).require().toString()")
    @Transactional(readOnly = true)
    public PublicInfo info() {
        Tenant t = tenants.current();
        List<Professional> activeProfessionals = professionals.findByActiveTrueOrderByDisplayNameAsc();
        Map<UUID, List<ServiceOffer>> offersByProfessional = offers.findAll().stream().filter(ServiceOffer::isActive)
                .collect(Collectors.groupingBy(ServiceOffer::getProfessionalId));

        java.util.Set<UUID> eligible = agendaSources.eligibleIds();
        List<PublicProfessional> pros = activeProfessionals.stream()
                .filter(p -> offersByProfessional.containsKey(p.getId()) && eligible.contains(p.getId()))
                .map(p -> new PublicProfessional(p.getId(), p.getDisplayName(), offersByProfessional.get(p.getId()).stream()
                        .map(o -> new PublicOffer(o.getServiceId(), o.getDurationMin(), o.getPriceCents())).toList()))
                .toList();

        Map<UUID, Integer> minPrice = pros.stream().flatMap(p -> p.offers().stream())
                .collect(Collectors.toMap(PublicOffer::itemId, PublicOffer::priceCents, Math::min));
        List<PublicItem> items = catalog.list(true).stream().filter(i -> minPrice.containsKey(i.id()))
                .map(i -> new PublicItem(i.id(), i.name(), i.kind(),
                        i.parts().stream().map(p -> p.name()).toList(), minPrice.get(i.id()))).toList();

        return new PublicInfo(t.getName(), t.getSlug(), t.getLogoUrl(), t.getPrimaryColor(), t.getSecondaryColor(),
                t.getAddress(), t.getPhone(), t.getTimezone(), t.getMinCancelNoticeMin(),
                tenants.businessHours(), items, pros, false); // bookingEnabled fica fora do cache
    }

    @Transactional(readOnly = true)
    public PublicDtos.CalendarResponse calendar(UUID itemId, UUID professionalId, String from, int days) {
        readiness.requireBookingEnabled();
        if (days < 1 || days > MAX_CALENDAR_DAYS) {
            throw ApiException.badRequest("days deve ficar entre 1 e " + MAX_CALENDAR_DAYS);
        }
        catalog.requireActive(itemId);
        Tenant t = tenants.current();
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(t.getTimezone())));
        LocalDate first = today;
        if (from != null && !from.isBlank()) {
            try {
                first = LocalDate.parse(from);
            } catch (DateTimeParseException e) {
                throw ApiException.badRequest("Data inválida. Use o formato AAAA-MM-DD");
            }
        }
        if (first.isBefore(today.minusYears(1)) || first.isAfter(today.plusYears(1))) {
            throw ApiException.badRequest("Data fora do intervalo permitido");
        }
        return new PublicDtos.CalendarResponse(t.getTimezone(), first,
                availability.calendar(itemId, professionalId, first, days));
    }

    @Transactional(readOnly = true)
    public AvailabilityResponse availability(UUID itemId, UUID professionalId, String at) {
        readiness.requireBookingEnabled();
        Tenant t = tenants.current();
        SlotFinder.Result result = availability.search(itemId, professionalId, parseLocal(at, t));
        Map<UUID, String> names = names(result);
        ZoneId zone = ZoneId.of(t.getTimezone());
        return new AvailabilityResponse(result.available(),
                result.exact() == null ? null : slotView(result.exact(), names, zone),
                result.suggestions().stream().map(s -> slotView(s, names, zone)).toList());
    }

    @Transactional
    public PublicDtos.HoldResponse hold(HoldRequest r, UUID authenticatedCustomerId) {
        readiness.requireBookingEnabled();
        if (r.itemId() == null) throw ApiException.badRequest("Escolha um serviço");
        Tenant t = tenants.current();
        Instant start = parseLocal(r.at(), t);

        consents.requireTransactional(authenticatedCustomerId, r.transactionalConsent());
        if (authenticatedCustomerId != null) {
            Appointment a = booking.holdAndConfirm(authenticatedCustomerId, r.itemId(), r.professionalId(), start);
            consents.recordFromBooking(authenticatedCustomerId, r.transactionalConsent(), r.marketingConsent());
            String token = jwt.issue(new AuthPrincipal(authenticatedCustomerId, TenantContext.require(), Role.CUSTOMER), CUSTOMER_TOKEN_TTL);
            return PublicDtos.HoldResponse.confirmed(a.getId(), a.getProfessionalId(), a.getStartAt(), token);
        }

        HoldResult h = booking.hold(r.itemId(), r.professionalId(), start, r.name(), r.email(), r.phone());
        return PublicDtos.HoldResponse.pending(h.appointmentId(), h.professionalId(), h.startAt(), h.holdExpiresAt());
    }

    /**
     * O token do cliente sai daqui: ele já provou que o celular é dele. Por isso os consentimentos só são
     * gravados neste passo, e não na reserva (que qualquer um faz digitando o celular de outra pessoa).
     * A exigência do aceite vem antes de tudo: erro depois do código conferido não desfaz a confirmação.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public ConfirmResponse confirm(UUID appointmentId, PublicDtos.ConfirmRequest r) {
        readiness.requireBookingEnabled();
        consents.requireTransactional(null, r.transactionalConsent());
        Appointment a = booking.confirm(appointmentId, r.code());
        consents.recordFromBooking(a.getCustomerId(), r.transactionalConsent(), r.marketingConsent());
        return new ConfirmResponse(customerToken(a.getCustomerId()), views.customer(List.of(a)).get(0));
    }

    @Transactional(noRollbackFor = ApiException.class)
    public PublicDtos.TokenResponse accessToken(String phone, String code) {
        Customer customer = booking.verifyAccessCode(phone, code);
        return new PublicDtos.TokenResponse(customerToken(customer.getId()));
    }

    @Transactional(readOnly = true)
    public PublicDtos.CustomerSession session(AuthPrincipal principal) {
        if (principal.role() != Role.CUSTOMER) throw ApiException.unauthorized("Não autenticado");
        return customers.findById(principal.subjectId())
                .filter(c -> c.getAnonymizedAt() == null)
                .map(c -> new PublicDtos.CustomerSession(c.getId(), c.getName()))
                .orElseThrow(() -> ApiException.unauthorized("Não autenticado"));
    }

    @Transactional(readOnly = true)
    public ConsentStatus consents(UUID customerId) {
        return consents.status(customerId);
    }

    /** O próprio cliente autoriza ou cancela o contato de reativação. */
    @Transactional
    public ConsentStatus setMarketingConsent(UUID customerId, Boolean granted) {
        if (granted == null) throw ApiException.badRequest("Informe granted (true ou false)");
        if (granted) consents.grant(customerId, ConsentType.MARKETING, AppointmentSource.LINK, null);
        else consents.revoke(customerId, ConsentType.MARKETING, AppointmentSource.LINK, null);
        return consents.status(customerId);
    }

    @Transactional
    public void resendVerificationCode(UUID appointmentId) {
        readiness.requireBookingEnabled();
        booking.resendCode(appointmentId);
    }

    @Transactional
    public PublicDtos.AccessCodeSent requestAccessCode(String phone) {
        readiness.requireBookingEnabled();
        booking.requestAccessCode(phone);
        return new PublicDtos.AccessCodeSent();
    }

    @Transactional
    public PublicAppointmentView reschedule(UUID customerId, UUID id,
                                            PublicDtos.RescheduleRequest r) {
        Tenant t = tenants.current();
        return appointmentService.reschedule(
                customerId,
                id,
                parseLocal(r.at(), t),
                r.professionalId(),
                r.shouldUseAnyProfessional()
        );    }

    private String customerToken(UUID customerId) {
        return jwt.issue(new AuthPrincipal(customerId, TenantContext.require(), Role.CUSTOMER), CUSTOMER_TOKEN_TTL);
    }

    private Map<UUID, String> names(SlotFinder.Result result) {
        List<UUID> ids = new java.util.ArrayList<>(result.suggestions().stream().map(SlotFinder.Slot::professionalId).toList());
        if (result.exact() != null) ids.add(result.exact().professionalId());
        return professionals.findAllById(ids.stream().distinct().toList()).stream()
                .collect(Collectors.toMap(Professional::getId, Professional::getDisplayName));
    }

    private static SlotView slotView(SlotFinder.Slot s, Map<UUID, String> names, ZoneId zone) {
        return new SlotView(s.professionalId(), names.get(s.professionalId()), s.start(),
                LocalDateTime.ofInstant(s.start(), zone).toString());
    }

    /** Converte "2027-01-12T10:00" (horário local do estabelecimento) para um instante. */
    static Instant parseLocal(String at, Tenant tenant) {
        try {
            return LocalDateTime.parse(at).atZone(ZoneId.of(tenant.getTimezone())).toInstant();
        } catch (DateTimeParseException | NullPointerException e) {
            throw ApiException.badRequest("Data e hora inválidas. Use o formato AAAA-MM-DDTHH:MM");
        }
    }
}
