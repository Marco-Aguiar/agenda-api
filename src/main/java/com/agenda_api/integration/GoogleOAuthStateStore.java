package com.agenda_api.integration;

import java.util.Optional;
import java.util.UUID;

/**
 * Guarda o estado temporário do OAuth do Google.
 *
 * O valor devolvido ao navegador é opaco e de uso único. Os identificadores
 * reais ficam somente no servidor, vinculados ao usuário que iniciou a conexão.
 */
public interface GoogleOAuthStateStore {

    String issue(PendingConnection pendingConnection);

    Optional<PendingConnection> consume(String state);

    record PendingConnection(UUID tenantId, UUID professionalId, UUID userId) {
    }
}
