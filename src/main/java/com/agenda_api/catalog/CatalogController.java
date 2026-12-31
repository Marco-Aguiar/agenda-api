package com.agenda_api.catalog;

import jakarta.validation.Valid;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.catalog.CatalogDtos.CatalogItemView;
import com.agenda_api.catalog.CatalogDtos.CreateComboRequest;
import com.agenda_api.catalog.CatalogDtos.CreateServiceRequest;
import com.agenda_api.catalog.CatalogDtos.UpdateItemRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/catalog")
public class CatalogController {

    private final CatalogService service;

    public CatalogController(CatalogService service) {
        this.service = service;
    }

    @GetMapping
    public List<CatalogItemView> list() {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        return service.list(false);
    }

    @PostMapping("/services")
    @ResponseStatus(HttpStatus.CREATED)
    public CatalogItemView createService(@Valid @RequestBody CreateServiceRequest request) {
        return service.createService(request);
    }

    @PostMapping("/combos")
    @ResponseStatus(HttpStatus.CREATED)
    public CatalogItemView createCombo(@Valid @RequestBody CreateComboRequest request) {
        return service.createCombo(request);
    }

    @PutMapping("/{id}")
    public CatalogItemView update(@PathVariable UUID id, @Valid @RequestBody UpdateItemRequest request) {
        return service.update(id, request);
    }
}
