package com.agenda_api.bot;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Estado da conversa de um cliente com o bot. */
@Entity
@Table(name = "bot_sessions")
public class BotSession {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false, updatable = false)
    private String phone;

    @Column(nullable = false)
    private String state = "MENU";

    @Column(nullable = false)
    private String data = "";

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BotSession() {}

    public BotSession(UUID tenantId, String phone, Instant now) {
        this.tenantId = tenantId;
        this.phone = phone;
        this.updatedAt = now;
    }

    public String getState() { return state; }
    public String getData() { return data; }

    public void update(BotState state, String data, Instant now) {
        this.state = state.name();
        this.data = data;
        this.updatedAt = now;
    }
}
