package com.agenda_api.legal;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface AuditEventRepository extends JpaRepository<AuditEvent, UUID> {

    @Query("""
            select e from AuditEvent e
            where (:customerId is null or e.customerId = :customerId)
            order by e.createdAt desc, e.id
            """)
    List<AuditEvent> search(@Param("customerId") UUID customerId, Pageable pageable);
}
