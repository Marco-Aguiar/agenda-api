package com.agenda_api.legal;

import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.common.tenant.TenantContext;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Grava e lista a trilha de auditoria. A gravação entra na transação de quem chama: ou vale tudo, ou nada. */
@Service
public class AuditService {

    public record AuditView(UUID id, AuditEvent.Action action, UUID actorId, Role actorRole, UUID customerId,
                            String detail, Instant createdAt) {}

    private final AuditEventRepository events;
    private final Clock clock;

    public AuditService(AuditEventRepository events, Clock clock) {
        this.events = events;
        this.clock = clock;
    }

    /** O autor é quem está logado (equipe ou cliente do link público). */
    public void record(AuditEvent.Action action, UUID customerId, String detail) {
        AuthPrincipal me = CurrentUser.require();
        record(action, me.subjectId(), me.role(), customerId, detail);
    }

    /** Para quando ainda não há sessão: cadastro do dono e confirmação do agendamento pelo código. */
    public void record(AuditEvent.Action action, UUID actorId, Role actorRole, UUID customerId, String detail) {
        events.save(new AuditEvent(TenantContext.require(), action, actorId, actorRole, customerId, detail,
                clock.instant()));
    }

    @Transactional(readOnly = true)
    public List<AuditView> list(UUID customerId, int page, int size) {
        CurrentUser.requireRole(Role.OWNER);
        return events.search(customerId, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100))).stream()
                .map(e -> new AuditView(e.getId(), e.getAction(), e.getActorId(), e.getActorRole(), e.getCustomerId(),
                        e.getDetail(), e.getCreatedAt()))
                .toList();
    }
}
