package com.agenda_api.appointment;

import jakarta.validation.Valid;
import com.agenda_api.appointment.AppointmentDtos.AppointmentView;
import com.agenda_api.appointment.AppointmentDtos.CreateManualAppointmentRequest;
import com.agenda_api.appointment.AppointmentDtos.RescheduleManualAppointmentRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Agenda do painel. O profissional só enxerga e altera os próprios agendamentos. */
@RestController
@RequestMapping("/api/appointments")
public class AppointmentController {

    private final AppointmentService service;

    public AppointmentController(AppointmentService service) {
        this.service = service;
    }

    /** from e to são datas (AAAA-MM-DD) no fuso do estabelecimento, inclusive. */
    @GetMapping
    public List<AppointmentView> agenda(@RequestParam String from, @RequestParam String to,
                                        @RequestParam(required = false) UUID professionalId) {
        return service.agenda(LocalDate.parse(from), LocalDate.parse(to), professionalId);
    }

    /** Cliente de telefone/balcão: nasce confirmado, sem código de verificação. */
    @PostMapping("/manual")
    @ResponseStatus(HttpStatus.CREATED)
    public AppointmentView createManual(@Valid @RequestBody CreateManualAppointmentRequest request) {
        return service.createManual(request);
    }

    @PostMapping("/{id}/reschedule")
    public AppointmentView rescheduleManual(@PathVariable UUID id,
                                            @Valid @RequestBody RescheduleManualAppointmentRequest request) {
        return service.rescheduleByStaff(id, request);
    }

    @PostMapping("/{id}/complete")
    public AppointmentView complete(@PathVariable UUID id) {
        return service.complete(id);
    }

    @PostMapping("/{id}/no-show")
    public AppointmentView noShow(@PathVariable UUID id) {
        return service.noShow(id);
    }

    @PostMapping("/{id}/cancel")
    public AppointmentView cancel(@PathVariable UUID id) {
        return service.cancelByStaff(id);
    }
}
