package com.agenda_api.auth;

import java.util.UUID;

/** Quem está fazendo a requisição. subjectId é o id do usuário (ou do cliente, no papel CUSTOMER). */
public record AuthPrincipal(UUID subjectId, UUID tenantId, Role role) {}
