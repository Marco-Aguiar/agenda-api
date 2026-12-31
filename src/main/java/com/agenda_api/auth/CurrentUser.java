package com.agenda_api.auth;

import com.agenda_api.common.error.ApiException;

import org.slf4j.MDC;

import java.util.Optional;

/** Usuário autenticado da requisição atual, na thread que a processa. */
public final class CurrentUser {

    private static final ThreadLocal<AuthPrincipal> CURRENT = new ThreadLocal<>();

    private CurrentUser() {}

    public static void set(AuthPrincipal principal) {
        CURRENT.set(principal);
        // Só o id (UUID): nada de nome, e-mail ou telefone no log.
        MDC.put("userId", String.valueOf(principal.subjectId()));
    }

    public static void clear() {
        CURRENT.remove();
        MDC.remove("userId");
    }

    public static Optional<AuthPrincipal> get() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static AuthPrincipal require() {
        return get().orElseThrow(() -> ApiException.unauthorized("Não autenticado"));
    }

    public static AuthPrincipal requireRole(Role... allowed) {
        AuthPrincipal p = require();
        for (Role r : allowed) {
            if (p.role() == r) return p;
        }
        throw ApiException.forbidden("Sem permissão para esta ação");
    }

    public static boolean isOwner() {
        return get().map(p -> p.role() == Role.OWNER).orElse(false);
    }
}
