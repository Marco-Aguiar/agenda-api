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
import com.agenda_api.booking.PublicDtos.ConfirmResponse;
import com.agenda_api.booking.PublicDtos.HoldRequest;
import com.agenda_api.booking.PublicDtos.HoldResponse;
import com.agenda_api.booking.PublicDtos.PublicInfo;
import com.agenda_api.booking.PublicDtos.RescheduleRequest;
import com.agenda_api.booking.PublicDtos.TokenResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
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
 * Com o token do cliente: me/appointments, cancelar e remarcar.
 */
@RestController
@RequestMapping("/api/public/{slug}")
public class PublicBookingController {

    private final PublicBookingService service;
    private final PublicTenantBinder binder;
    private final AppointmentService appointments;

    public PublicBookingController(PublicBookingService service, PublicTenantBinder binder,
                                   AppointmentService appointments) {
        this.service = service;
        this.binder = binder;
        this.appointments = appointments;
    }

    @GetMapping
    public PublicInfo info(@PathVariable String slug) {
        binder.bind(slug);
        return service.info();
    }

    /** at: data e hora desejadas no fuso do estabelecimento, como 2027-01-12T10:00. professionalId vazio = qualquer. */
    @GetMapping("/availability")
    public AvailabilityResponse availability(@PathVariable String slug, @RequestParam UUID itemId,
                                             @RequestParam(required = false) UUID professionalId,
                                             @RequestParam String at) {
        binder.bind(slug);
        return service.availability(itemId, professionalId, at);
    }

    @PostMapping("/appointments")
    @ResponseStatus(HttpStatus.CREATED)
    public HoldResponse hold(@PathVariable String slug, @Valid @RequestBody HoldRequest request) {
        binder.bind(slug);
        UUID customerId = com.agenda_api.auth.CurrentUser.get()
                .filter(p -> p.role() == com.agenda_api.auth.Role.CUSTOMER)
                .map(com.agenda_api.auth.AuthPrincipal::subjectId)
                .orElse(null);
        return service.hold(request, customerId);
    }

    @PostMapping("/appointments/{id}/confirm")
    public ConfirmResponse confirm(@PathVariable String slug, @PathVariable UUID id, @Valid @RequestBody ConfirmRequest request) {
        binder.bind(slug);
        return service.confirm(id, request.code());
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
    public TokenResponse token(@PathVariable String slug, @Valid @RequestBody AccessTokenRequest request) {
        binder.bind(slug);
        return service.accessToken(request.phone(), request.code());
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
