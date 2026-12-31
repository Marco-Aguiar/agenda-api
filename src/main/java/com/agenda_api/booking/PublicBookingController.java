package com.agenda_api.booking;

import jakarta.validation.Valid;
import com.agenda_api.appointment.AppointmentDtos.CancelResult;
import com.agenda_api.appointment.AppointmentDtos.PublicAppointmentView;
import com.agenda_api.appointment.AppointmentService;
import com.agenda_api.booking.PublicDtos.AccessCodeRequest;
import com.agenda_api.booking.PublicDtos.AccessCodeSent;
import com.agenda_api.booking.PublicDtos.AccessTokenRequest;
import com.agenda_api.booking.PublicDtos.AvailabilityResponse;
import com.agenda_api.booking.PublicDtos.ConfirmRequest;
import com.agenda_api.auth.RevokedSessions;
import com.agenda_api.auth.SessionCookies;
import com.agenda_api.booking.PublicDtos.ConfirmResponse;
import com.agenda_api.booking.PublicDtos.CustomerSession;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import com.agenda_api.booking.PublicDtos.HoldRequest;
import com.agenda_api.booking.PublicDtos.HoldResponse;
import com.agenda_api.booking.PublicDtos.PublicInfo;
import com.agenda_api.booking.PublicDtos.RescheduleRequest;
import com.agenda_api.booking.PublicDtos.TokenResponse;
import com.agenda_api.tenant.ReadinessService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Link público de cada estabelecimento: /api/public/{slug}/...
 * Fluxo: info, availability, hold (reserva 10 min + código por WhatsApp), confirm (devolve o token do cliente).
 * Com a sessão do cliente (cookie daquele estabelecimento ou Bearer legado): me, me/appointments, cancelar e remarcar.
 */
@RestController
@RequestMapping("/api/public/{slug}")
public class PublicBookingController {

    private final PublicBookingService service;
    private final PublicTenantBinder binder;
    private final AppointmentService appointments;
    private final SessionCookies cookies;
    private final RevokedSessions revoked;

    private final ReadinessService readiness;

    public PublicBookingController(PublicBookingService service, PublicTenantBinder binder, ReadinessService readiness,
                                   AppointmentService appointments, SessionCookies cookies, RevokedSessions revoked) {
        this.service = service;
        this.readiness = readiness;
        this.binder = binder;
        this.appointments = appointments;
        this.cookies = cookies;
        this.revoked = revoked;
    }

    @GetMapping
    public PublicInfo info(@PathVariable String slug) {
        binder.bind(slug);
        return service.info().withBookingEnabled(readiness.assess().ready());
    }

    /** at: data e hora desejadas no fuso do estabelecimento, como 2027-01-12T10:00. professionalId vazio = qualquer. */
    @GetMapping("/availability")
    public AvailabilityResponse availability(@PathVariable String slug, @RequestParam UUID itemId,
                                             @RequestParam(required = false) UUID professionalId,
                                             @RequestParam String at) {
        binder.bind(slug);
        return service.availability(itemId, professionalId, at);
    }

    /** Calendário sem dados de clientes. from vazio = hoje no fuso do estabelecimento. */
    @GetMapping("/availability/calendar")
    public PublicDtos.CalendarResponse calendar(@PathVariable String slug, @RequestParam UUID itemId,
                                                @RequestParam(required = false) UUID professionalId,
                                                @RequestParam(required = false) String from,
                                                @RequestParam(defaultValue = "14") int days) {
        binder.bind(slug);
        return service.calendar(itemId, professionalId, from, days);
    }

    @PostMapping("/appointments")
    @ResponseStatus(HttpStatus.CREATED)
    public HoldResponse hold(@PathVariable String slug, @Valid @RequestBody HoldRequest request,
                             HttpServletResponse response) {
        binder.bind(slug);
        UUID customerId = com.agenda_api.auth.CurrentUser.get()
                .filter(p -> p.role() == com.agenda_api.auth.Role.CUSTOMER)
                .map(com.agenda_api.auth.AuthPrincipal::subjectId)
                .orElse(null);
        HoldResponse hold = service.hold(request, customerId);
        if (hold.customerToken() != null) cookies.setCustomer(response, slug, hold.customerToken());
        return hold;
    }

    @PostMapping("/appointments/{id}/confirm")
    public ConfirmResponse confirm(@PathVariable String slug, @PathVariable UUID id,
                                   @Valid @RequestBody ConfirmRequest request, HttpServletResponse response) {
        binder.bind(slug);
        ConfirmResponse confirmed = service.confirm(id, request);
        cookies.setCustomer(response, slug, confirmed.token());
        return confirmed;
    }

    @PostMapping("/appointments/{id}/resend-code")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resendCode(@PathVariable String slug, @PathVariable UUID id) {
        binder.bind(slug);
        service.resendVerificationCode(id);
    }

    @PostMapping("/me/code")
    public AccessCodeSent requestCode(@PathVariable String slug, @Valid @RequestBody AccessCodeRequest request) {
        binder.bind(slug);
        return service.requestAccessCode(request.phone());
    }

    @PostMapping("/me/token")
    public TokenResponse token(@PathVariable String slug, @Valid @RequestBody AccessTokenRequest request,
                               HttpServletResponse response) {
        binder.bind(slug);
        TokenResponse token = service.accessToken(request.phone(), request.code());
        cookies.setCustomer(response, slug, token.token());
        return token;
    }

    /** O cliente está identificado neste estabelecimento? 401 se não. */
    @GetMapping("/me")
    public CustomerSession me(@PathVariable String slug) {
        binder.bind(slug);
        return service.session(com.agenda_api.auth.CurrentUser.require());
    }

    /** Aberto e idempotente: apaga o cookie deste estabelecimento e revoga o token que veio, se veio algum. */
    @PostMapping("/me/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@PathVariable String slug, HttpServletRequest request, HttpServletResponse response) {
        String token = SessionCookies.token(request);
        if (token != null) revoked.revoke(token, SessionCookies.CUSTOMER_TTL);
        cookies.clearCustomer(response, slug);
    }

    /** Consentimentos do cliente identificado (vigentes e histórico). */
    @GetMapping("/me/consents")
    public com.agenda_api.legal.ConsentService.ConsentStatus myConsents(@PathVariable String slug) {
        return service.consents(binder.requireCustomer(slug));
    }

    /** O cliente autoriza ou cancela o contato de reativação: {"granted": true|false}. */
    @PutMapping("/me/consents/marketing")
    public com.agenda_api.legal.ConsentService.ConsentStatus setMarketingConsent(
            @PathVariable String slug, @RequestBody PublicDtos.MarketingConsentRequest request) {
        return service.setMarketingConsent(binder.requireCustomer(slug), request == null ? null : request.granted());
    }

    @GetMapping("/me/appointments")
    public List<PublicAppointmentView> myAppointments(@PathVariable String slug) {
        UUID customerId = binder.requireCustomer(slug);
        return appointments.upcomingForCustomer(customerId);
    }

    @PostMapping("/me/appointments/{id}/cancel")
    public CancelResult cancel(@PathVariable String slug, @PathVariable UUID id) {
        UUID customerId = binder.requireCustomer(slug);
        return appointments.cancelByCustomer(customerId, id);
    }

    @PostMapping("/me/appointments/{id}/reschedule")
    public PublicAppointmentView reschedule(@PathVariable String slug, @PathVariable UUID id,
                                            @Valid @RequestBody RescheduleRequest request) {
        UUID customerId = binder.requireCustomer(slug);
        return service.reschedule(customerId, id, request);
    }
}
