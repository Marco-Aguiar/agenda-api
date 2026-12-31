package com.agenda_api.rotation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Lugar de um profissional na fila do rodízio. Tabela rotation_queue. */
@Entity
@Table(name = "rotation_queue")
public class RotationEntry {

    @Id
    @Column(name = "professional_id")
    private UUID professionalId;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    /** Agendamentos confirmados via rodízio. */
    @Column(nullable = false)
    private int turns;

    /** Crédito de entrada/retorno: nivela com quem menos recebeu, sem inventar atendimento. */
    @Column(name = "entry_credit", nullable = false)
    private int entryCredit;

    @Column(name = "last_turn_at")
    private Instant lastTurnAt;

    protected RotationEntry() {}

    public RotationEntry(UUID tenantId, UUID professionalId) {
        this.tenantId = tenantId;
        this.professionalId = professionalId;
    }

    public UUID getProfessionalId() { return professionalId; }
    public int getTurns() { return turns; }
    public int getEntryCredit() { return entryCredit; }
    public Instant getLastTurnAt() { return lastTurnAt; }

    /** Peso na fila: quem tem menos é atendido primeiro. */
    public int load() {
        return entryCredit + turns;
    }

    public void countTurn(Instant now) {
        turns++;
        lastTurnAt = now;
    }

    /** Entra (ou volta) no nível de quem menos recebeu e atrás de quem está empatado com ele. */
    public void enterAt(int floor, Instant now) {
        if (load() < floor) entryCredit = floor - turns;
        lastTurnAt = now;
    }
}
