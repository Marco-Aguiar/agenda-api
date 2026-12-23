package com.agenda_api.auth;

/** Papéis do sistema. CUSTOMER só existe no token do cliente do link público. */
public enum Role {
    OWNER,
    MANAGER,
    PROFESSIONAL,
    CUSTOMER
}
