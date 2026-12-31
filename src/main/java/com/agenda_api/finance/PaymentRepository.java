package com.agenda_api.finance;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Toda soma considera só pagamentos vigentes (supersededAt nulo). O tenant é filtrado pelo RLS. */
public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    Optional<Payment> findByAppointmentIdAndSupersededAtIsNull(UUID appointmentId);

    List<Payment> findByAppointmentIdInAndSupersededAtIsNull(Collection<UUID> appointmentIds);

    List<Payment> findByAppointmentIdOrderByRecordedAtDesc(UUID appointmentId);

    /** Pagamentos confirmados (vigentes) do cliente, para a exportação de dados. */
    List<Payment> findByCustomerIdAndSupersededAtIsNullOrderByServiceAtDesc(UUID customerId);

    /** Linhas: professionalId, recebido, parte do profissional, parte da casa, quantidade. */
    @Query("""
            select p.professionalId, sum(p.paidCents), sum(p.professionalCents), sum(p.houseCents), count(p)
            from Payment p
            where p.supersededAt is null and p.serviceAt >= :from and p.serviceAt < :to
              and (:professionalId is null or p.professionalId = :professionalId)
            group by p.professionalId
            """)
    List<Object[]> totalsByProfessional(@Param("from") Instant from, @Param("to") Instant to,
                                        @Param("professionalId") UUID professionalId);

    /** Linhas: forma de pagamento, recebido, quantidade. */
    @Query("""
            select p.method, sum(p.paidCents), count(p)
            from Payment p
            where p.supersededAt is null and p.serviceAt >= :from and p.serviceAt < :to
              and (:professionalId is null or p.professionalId = :professionalId)
            group by p.method
            """)
    List<Object[]> totalsByMethod(@Param("from") Instant from, @Param("to") Instant to,
                                  @Param("professionalId") UUID professionalId);

    /** Uma linha: total gasto confirmado, quantidade de atendimentos pagos. */
    @Query("""
            select coalesce(sum(p.paidCents), 0), count(p)
            from Payment p
            where p.supersededAt is null and p.customerId = :customerId
              and (:professionalId is null or p.professionalId = :professionalId)
            """)
    List<Object[]> customerTotals(@Param("customerId") UUID customerId, @Param("professionalId") UUID professionalId);
}
