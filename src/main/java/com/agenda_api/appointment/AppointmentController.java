package com.agenda_api.appointment;

import com.agenda_api.appointment.AppointmentDtos.AppointmentView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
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
