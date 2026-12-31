package com.agenda_api.rotation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface RotationRepository extends JpaRepository<RotationEntry, UUID> {

    /** Trava a fila do estabelecimento até o fim da transação: uma escolha de rodízio por vez. */
    @Query(value = "SELECT pg_advisory_xact_lock(hashtextextended('rotation:' || :tenantId, 0)) IS NOT NULL",
            nativeQuery = true)
    boolean lock(@Param("tenantId") String tenantId);
}
