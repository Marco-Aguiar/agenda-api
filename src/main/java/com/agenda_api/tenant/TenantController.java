package com.agenda_api.tenant;

import jakarta.validation.Valid;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.tenant.TenantDtos.BusinessHourDto;
import com.agenda_api.tenant.TenantDtos.ReminderRuleDto;
import com.agenda_api.tenant.TenantDtos.TenantResponse;
import com.agenda_api.tenant.TenantDtos.UpdateTenantRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/tenant")
public class TenantController {

    private final TenantService service;
    private final ReadinessService readiness;

    public TenantController(TenantService service, ReadinessService readiness) {
        this.service = service;
        this.readiness = readiness;
    }

    @GetMapping
    public TenantResponse get() {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        return service.get();
    }

    /** O que falta para liberar o agendamento no link público. */
    @GetMapping("/readiness")
    public ReadinessService.Readiness readiness() {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        return readiness.assess();
    }

    @PutMapping
    public TenantResponse update(@Valid @RequestBody UpdateTenantRequest request) {
        return service.update(request);
    }

    @GetMapping("/business-hours")
    public List<BusinessHourDto> businessHours() {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        return service.businessHours();
    }

    @PutMapping("/business-hours")
    public List<BusinessHourDto> replaceBusinessHours(@RequestBody List<BusinessHourDto> items) {
        return service.replaceBusinessHours(items);
    }

    @GetMapping("/reminder-rules")
    public List<ReminderRuleDto> getReminderRules() {
        return service.reminderRules();
    }

    @PutMapping("/reminder-rules")
    public List<ReminderRuleDto> replaceReminderRules(@RequestBody List<ReminderRuleDto> items) {
        return service.replaceReminderRules(items);
    }
}
