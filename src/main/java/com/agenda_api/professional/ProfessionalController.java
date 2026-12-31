package com.agenda_api.professional;

import jakarta.validation.Valid;
import com.agenda_api.professional.ProfessionalDtos.CreateOwnProfessionalRequest;
import com.agenda_api.professional.ProfessionalDtos.CreateProfessionalRequest;
import com.agenda_api.professional.ProfessionalDtos.ExceptionRequest;
import com.agenda_api.professional.ProfessionalDtos.ExceptionView;
import com.agenda_api.professional.ProfessionalDtos.OfferDto;
import com.agenda_api.professional.ProfessionalDtos.ProfessionalView;
import com.agenda_api.professional.ProfessionalDtos.UpdateProfessionalRequest;
import com.agenda_api.professional.ProfessionalDtos.WorkWindowDto;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/professionals")
public class ProfessionalController {

    private final ProfessionalService service;

    public ProfessionalController(ProfessionalService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProfessionalView create(@Valid @RequestBody CreateProfessionalRequest request) {
        return service.create(request);
    }

    /** Dono que também atende cria o próprio perfil profissional usando o mesmo login. */
    @PostMapping("/me")
    @ResponseStatus(HttpStatus.CREATED)
    public ProfessionalView createOwn(@Valid @RequestBody(required = false) CreateOwnProfessionalRequest request) {
        return service.createForOwner(request != null ? request.displayName() : null);
    }

    @GetMapping
    public List<ProfessionalView> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public ProfessionalView get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    public ProfessionalView update(@PathVariable UUID id, @Valid @RequestBody UpdateProfessionalRequest request) {
        return service.update(id, request);
    }

    /** Comissão do profissional sobre o valor pago. Só o dono. */
    @PutMapping("/{id}/commission")
    public ProfessionalView updateCommission(@PathVariable UUID id,
                                             @RequestBody ProfessionalDtos.UpdateCommissionRequest request) {
        return service.updateCommission(id, request);
    }

    @GetMapping("/{id}/work-windows")
    public List<WorkWindowDto> workWindows(@PathVariable UUID id) {
        return service.workWindows(id);
    }

    @PutMapping("/{id}/work-windows")
    public List<WorkWindowDto> replaceWorkWindows(@PathVariable UUID id, @RequestBody List<WorkWindowDto> items) {
        return service.replaceWorkWindows(id, items);
    }

    @GetMapping("/{id}/exceptions")
    public List<ExceptionView> exceptions(@PathVariable UUID id, @RequestParam String from, @RequestParam String to) {
        return service.exceptions(id, LocalDate.parse(from), LocalDate.parse(to));
    }

    @PostMapping("/{id}/exceptions")
    @ResponseStatus(HttpStatus.CREATED)
    public ExceptionView addException(@PathVariable UUID id, @Valid @RequestBody ExceptionRequest request) {
        return service.addException(id, request);
    }

    @DeleteMapping("/{id}/exceptions/{exceptionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteException(@PathVariable UUID id, @PathVariable UUID exceptionId) {
        service.deleteException(id, exceptionId);
    }

    /** Fonte da agenda: GOOGLE, INTERNAL ou NONE (inelegível para o link público, o rodízio e o bot). */
    @GetMapping("/{id}/agenda-source")
    public AgendaSourceService.AgendaSourceView agendaSource(@PathVariable UUID id) {
        return service.agendaSource(id);
    }

    /** Declara que o profissional usa somente a agenda interna da Temlina. */
    @PutMapping("/{id}/agenda-source/internal")
    public AgendaSourceService.AgendaSourceView declareInternalAgenda(@PathVariable UUID id) {
        return service.declareInternalAgenda(id);
    }

    @DeleteMapping("/{id}/agenda-source/internal")
    public AgendaSourceService.AgendaSourceView revokeInternalAgenda(@PathVariable UUID id) {
        return service.revokeInternalAgenda(id);
    }

    @GetMapping("/{id}/services")
    public List<OfferDto> offers(@PathVariable UUID id) {
        return service.offers(id);
    }

    @PutMapping("/{id}/services")
    public List<OfferDto> replaceOffers(@PathVariable UUID id, @RequestBody List<OfferDto> items) {
        return service.replaceOffers(id, items);
    }
}
