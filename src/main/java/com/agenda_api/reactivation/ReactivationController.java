package com.agenda_api.reactivation;

import com.agenda_api.reactivation.ReactivationDtos.ContactRequest;
import com.agenda_api.reactivation.ReactivationDtos.ContactView;
import com.agenda_api.reactivation.ReactivationDtos.InactiveCustomer;
import com.agenda_api.reactivation.ReactivationDtos.OptOutRequest;
import com.agenda_api.reactivation.ReactivationDtos.ReactivationStatus;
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

/** Clientes sumidos e controle manual de reativação. Nenhuma mensagem é enviada por aqui. */
@RestController
@RequestMapping("/api/customers")
public class ReactivationController {

    private final ReactivationService service;

    public ReactivationController(ReactivationService service) {
        this.service = service;
    }

    @GetMapping("/inactive")
    public List<InactiveCustomer> inactive(@RequestParam(defaultValue = "" + ReactivationService.DEFAULT_DAYS) int days,
                                           @RequestParam(defaultValue = "false") boolean includeNeverVisited,
                                           @RequestParam(defaultValue = "days") String sort,
                                           @RequestParam(defaultValue = "" + ReactivationService.DEFAULT_RECONTACT_DAYS) int recontactDays,
                                           @RequestParam(defaultValue = "false") boolean eligibleOnly,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size) {
        return service.inactive(days, includeNeverVisited, sort, recontactDays, eligibleOnly, page, size);
    }

    @GetMapping("/{id}/reactivation")
    public ReactivationStatus status(@PathVariable UUID id) {
        return service.status(id);
    }

    @PostMapping("/{id}/reactivation/contact")
    @ResponseStatus(HttpStatus.CREATED)
    public ContactView markContacted(@PathVariable UUID id, @RequestBody(required = false) ContactRequest request) {
        return service.markContacted(id, request == null ? null : request.note());
    }

    @PutMapping("/{id}/reactivation/opt-out")
    public ReactivationStatus setOptOut(@PathVariable UUID id, @RequestBody OptOutRequest request) {
        return service.setOptOut(id, request == null ? null : request.optOut());
    }
}
