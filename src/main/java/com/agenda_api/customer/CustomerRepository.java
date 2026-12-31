package com.agenda_api.customer;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** O isolamento por estabelecimento é feito pelo RLS do banco: toda consulta já vem filtrada. */
public interface CustomerRepository extends JpaRepository<Customer, UUID> {

    Optional<Customer> findByPhone(String phone);

    /**
     * Clientes sumidos. Colunas: id, nome, telefone, cadastro, última visita concluída (do estabelecimento),
     * visitas concluídas, gasto confirmado, serviço mais feito, último contato de reativação, quem contatou,
     * tem consentimento de marketing vigente (sem ele o cliente vem na lista, mas inelegível).
     * Com professionalId, só entra quem ele já atendeu, e visitas/gasto/serviço contam só os atendimentos dele.
     * Fora da lista: opt-out, anonimizado, bloqueado, com agendamento futuro confirmado, contatado depois de contactCutoff.
     * professionalId vem como texto porque parâmetro uuid nulo em SQL nativo não tem tipo.
     */
    @Query(value = """
            SELECT c.id, c.name, c.phone, c.created_at, lv.last_visit, v.visits, sp.spent, top.service_id,
                   lc.contacted_at, lc.contacted_by, mk.id IS NOT NULL AS marketing
            FROM customers c
            LEFT JOIN customer_consents mk
                   ON mk.customer_id = c.id AND mk.type = 'MARKETING' AND mk.revoked_at IS NULL
            LEFT JOIN LATERAL (
                SELECT max(a.start_at) AS last_visit FROM appointments a
                WHERE a.customer_id = c.id AND a.status = 'COMPLETED') lv ON true
            LEFT JOIN LATERAL (
                SELECT count(*) AS visits FROM appointments a
                WHERE a.customer_id = c.id AND a.status = 'COMPLETED'
                  AND (CAST(:professionalId AS uuid) IS NULL OR a.professional_id = CAST(:professionalId AS uuid))) v ON true
            LEFT JOIN LATERAL (
                SELECT COALESCE(sum(p.paid_cents), 0) AS spent FROM appointment_payments p
                WHERE p.customer_id = c.id AND p.superseded_at IS NULL
                  AND (CAST(:professionalId AS uuid) IS NULL OR p.professional_id = CAST(:professionalId AS uuid))) sp ON true
            LEFT JOIN LATERAL (
                SELECT a.service_id FROM appointments a
                WHERE a.customer_id = c.id AND a.status = 'COMPLETED'
                  AND (CAST(:professionalId AS uuid) IS NULL OR a.professional_id = CAST(:professionalId AS uuid))
                GROUP BY a.service_id ORDER BY count(*) DESC, a.service_id LIMIT 1) top ON true
            LEFT JOIN LATERAL (
                SELECT rc.contacted_at, rc.contacted_by FROM reactivation_contacts rc
                WHERE rc.customer_id = c.id ORDER BY rc.contacted_at DESC LIMIT 1) lc ON true
            WHERE c.tenant_id = CAST(:tenantId AS uuid)
              AND c.reactivation_opt_out_at IS NULL
              AND c.anonymized_at IS NULL
              AND (NOT :eligibleOnly OR mk.id IS NOT NULL)
              AND NOT EXISTS (SELECT 1 FROM customer_blocks b WHERE b.customer_id = c.id AND b.unblocked_at IS NULL)
              AND NOT EXISTS (SELECT 1 FROM appointments a
                              WHERE a.customer_id = c.id AND a.status = 'CONFIRMED' AND a.start_at > :now)
              AND (lc.contacted_at IS NULL OR lc.contacted_at < :contactCutoff)
              AND (CAST(:professionalId AS uuid) IS NULL OR EXISTS (
                    SELECT 1 FROM appointments a
                    WHERE a.customer_id = c.id AND a.professional_id = CAST(:professionalId AS uuid)))
              AND (lv.last_visit < :cutoff OR (:includeNeverVisited AND lv.last_visit IS NULL AND c.created_at < :cutoff))
            ORDER BY CASE WHEN :bySpent THEN sp.spent END DESC NULLS LAST,
                     COALESCE(lv.last_visit, c.created_at) ASC, c.id
            LIMIT :limit OFFSET :offset
            """, nativeQuery = true)
    List<Object[]> findInactive(@Param("tenantId") String tenantId, @Param("professionalId") String professionalId,
                                @Param("now") Instant now, @Param("cutoff") Instant cutoff,
                                @Param("contactCutoff") Instant contactCutoff,
                                @Param("includeNeverVisited") boolean includeNeverVisited,
                                @Param("eligibleOnly") boolean eligibleOnly,
                                @Param("bySpent") boolean bySpent, @Param("limit") int limit,
                                @Param("offset") int offset);

    @Query("""
            select c from Customer c
            where c.anonymizedAt is null
              and (lower(c.name) like lower(concat('%', :term, '%')) or c.phone like concat('%', :term, '%'))
            order by c.name
            """)
    List<Customer> search(@Param("term") String term, Pageable pageable);

    /** Clientes que já têm (ou tiveram) atendimento com o profissional. */
    @Query("""
            select c from Customer c
            where c.id in (select a.customerId from Appointment a where a.professionalId = :professionalId)
              and c.anonymizedAt is null
              and (lower(c.name) like lower(concat('%', :term, '%')) or c.phone like concat('%', :term, '%'))
            order by c.name
            """)
    List<Customer> searchForProfessional(@Param("term") String term, @Param("professionalId") UUID professionalId,
                                         Pageable pageable);
}
