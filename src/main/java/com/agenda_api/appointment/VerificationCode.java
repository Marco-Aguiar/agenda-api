package com.agenda_api.appointment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Código de verificação do celular. purpose: BOOKING (confirma um agendamento) ou ACCESS (área do cliente). */
@Entity
@Table(name = "verification_codes")
public class VerificationCode {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false, updatable = false)
    private String phone;

    @Column(name = "code_hash", nullable = false, updatable = false)
    private String codeHash;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "appointment_id", updatable = false)
    private UUID appointmentId;

    @Column(nullable = false, updatable = false)
    private String purpose;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    protected VerificationCode() {}

    public VerificationCode(UUID tenantId, String phone, String codeHash, Instant expiresAt, UUID appointmentId,
                            String purpose) {
        this.tenantId = tenantId;
        this.phone = phone;
        this.codeHash = codeHash;
        this.expiresAt = expiresAt;
        this.appointmentId = appointmentId;
        this.purpose = purpose;
    }

    public String getCodeHash() { return codeHash; }
    public int getAttempts() { return attempts; }
    public Instant getExpiresAt() { return expiresAt; }

    public void registerAttempt() { this.attempts++; }
    public void consume(Instant at) { this.consumedAt = at; }
}
