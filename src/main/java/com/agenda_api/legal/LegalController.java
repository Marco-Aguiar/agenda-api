package com.agenda_api.legal;

import com.agenda_api.legal.AuditService.AuditView;
import com.agenda_api.legal.ConsentService.ConsentStatus;
import com.agenda_api.legal.CustomerPrivacyService.AnonymizeRequest;
import com.agenda_api.legal.CustomerPrivacyService.AnonymizeResult;
import com.agenda_api.legal.CustomerPrivacyService.Export;
import com.agenda_api.legal.CustomerPrivacyService.MarketingRequest;
import com.agenda_api.legal.LegalService.AcceptRequest;
import com.agenda_api.legal.LegalService.AcceptanceStatus;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** LGPD: documentos legais, aceite do dono, auditoria e direitos do titular (exportar, consentir, excluir). */
@RestController
public class LegalController {

    private final LegalService legal;
    private final AuditService audit;
    private final CustomerPrivacyService privacy;

    public LegalController(LegalService legal, AuditService audit, CustomerPrivacyService privacy) {
        this.legal = legal;
        this.audit = audit;
        this.privacy = privacy;
    }

    /** Público: versão vigente dos termos, da política e dos textos de consentimento. */
    @GetMapping("/api/legal")
    public LegalService.Current current() {
        return legal.current();
    }

    @GetMapping("/api/legal/acceptance")
    public AcceptanceStatus acceptance() {
        return legal.status();
    }

    @PostMapping("/api/legal/acceptance")
    public AcceptanceStatus accept(@Valid @RequestBody AcceptRequest request) {
        return legal.accept(request);
    }

    @GetMapping("/api/audit")
    public List<AuditView> audit(@RequestParam(required = false) UUID customerId,
                                 @RequestParam(defaultValue = "0") int page,
                                 @RequestParam(defaultValue = "50") int size) {
        return audit.list(customerId, page, size);
    }

    @GetMapping("/api/customers/{id}/export")
    public Export export(@PathVariable UUID id) {
        return privacy.export(id);
    }

    @PostMapping("/api/customers/{id}/anonymize")
    public AnonymizeResult anonymize(@PathVariable UUID id, @RequestBody(required = false) AnonymizeRequest request) {
        return privacy.anonymize(id, request == null ? null : request.reason());
    }

    @GetMapping("/api/customers/{id}/consents")
    public ConsentStatus consents(@PathVariable UUID id) {
        return privacy.consents(id);
    }

    @PutMapping("/api/customers/{id}/consents/marketing")
    public ConsentStatus setMarketing(@PathVariable UUID id, @RequestBody MarketingRequest request) {
        return privacy.setMarketing(id, request == null ? null : request.granted());
    }
}
