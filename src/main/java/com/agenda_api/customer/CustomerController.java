package com.agenda_api.customer;

import com.agenda_api.appointment.AppointmentDtos.AppointmentView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/customers")
public class CustomerController {

    private final CustomerService service;

    public CustomerController(CustomerService service) {
        this.service = service;
    }

    @GetMapping
    public List<CustomerResponse> list(@RequestParam(defaultValue = "") String search,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        return service.search(search, page, size);
    }

    @GetMapping("/{id}")
    public CustomerResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    /** Ficha: visitas, faltas, última visita, gasto confirmado, ticket médio, serviços mais feitos. */
    @GetMapping("/{id}/summary")
    public CustomerSummary summary(@PathVariable UUID id) {
        return service.summary(id);
    }

    /** Atendimentos anteriores (e futuros) do cliente, do mais recente para o mais antigo. */
    @GetMapping("/{id}/appointments")
    public List<AppointmentView> history(@PathVariable UUID id,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        return service.history(id, page, size);
    }

    @PostMapping("/{id}/block")
    public CustomerResponse block(@PathVariable UUID id) {
        return service.block(id);
    }

    @PostMapping("/{id}/unblock")
    public CustomerResponse unblock(@PathVariable UUID id) {
        return service.unblock(id);
    }
}
