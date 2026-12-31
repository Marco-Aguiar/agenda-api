package com.agenda_api.appointment;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface AppointmentRepository extends JpaRepository<Appointment, UUID> {

    @Query("""
            select a from Appointment a
            where a.professionalId in :ids and a.status in :statuses and a.startAt < :to and a.endAt > :from
            """)
    List<Appointment> findOverlapping(@Param("ids") Collection<UUID> professionalIds,
                                      @Param("statuses") Collection<AppointmentStatus> statuses,
                                      @Param("from") Instant from, @Param("to") Instant to);

    @Query("""
            select count(a) from Appointment a
            where a.professionalId = :professionalId and a.status in :statuses
              and a.startAt < :to and a.endAt > :from
            """)
    long countOverlapping(@Param("professionalId") UUID professionalId,
                          @Param("statuses") Collection<AppointmentStatus> statuses,
                          @Param("from") Instant from, @Param("to") Instant to);

    /** Agendamentos ativos futuros do cliente: confirmados ou reservas ainda dentro do prazo. */
    @Query("""
            select count(a) from Appointment a
            where a.customerId = :customerId
              and ((a.status = com.agenda_api.appointment.AppointmentStatus.CONFIRMED and a.endAt > :now)
                or (a.status = com.agenda_api.appointment.AppointmentStatus.HOLD and a.holdExpiresAt > :now))
            """)
    long countActiveByCustomer(@Param("customerId") UUID customerId, @Param("now") Instant now);

    @Modifying
    @Query("""
            delete from Appointment a
            where a.status = com.agenda_api.appointment.AppointmentStatus.HOLD and a.holdExpiresAt < :now
            """)
    int deleteExpiredHolds(@Param("now") Instant now);

    @Query("""
            select a from Appointment a
            where a.startAt >= :from and a.startAt < :to and a.status not in :excluded
            order by a.startAt
            """)
    List<Appointment> findInRange(@Param("from") Instant from, @Param("to") Instant to,
                                  @Param("excluded") Collection<AppointmentStatus> excluded);

    @Query("""
            select a from Appointment a
            where a.professionalId = :professionalId and a.startAt >= :from and a.startAt < :to
              and a.status not in :excluded
            order by a.startAt
            """)
    List<Appointment> findForProfessionalInRange(@Param("professionalId") UUID professionalId,
                                                 @Param("from") Instant from, @Param("to") Instant to,
                                                 @Param("excluded") Collection<AppointmentStatus> excluded);

    List<Appointment> findByCustomerIdAndStatusAndEndAtAfterOrderByStartAtAsc(UUID customerId,
                                                                              AppointmentStatus status, Instant now);

    List<Appointment> findByStatusAndEndAtBefore(AppointmentStatus status, Instant before);

    @Query("""
            select a from Appointment a
            where a.status = com.agenda_api.appointment.AppointmentStatus.CONFIRMED
              and a.startAt > :now and a.startAt <= :until
            """)
    List<Appointment> findConfirmedStartingBetween(@Param("now") Instant now, @Param("until") Instant until);

    long countByCustomerIdAndStatus(UUID customerId, AppointmentStatus status);

    /** Linhas: professionalId, reservas de rodízio ainda dentro do prazo (vez provisória). */
    @Query("""
            select a.professionalId, count(a) from Appointment a
            where a.viaRotation = true and a.status = com.agenda_api.appointment.AppointmentStatus.HOLD
              and a.holdExpiresAt > :now
            group by a.professionalId
            """)
    List<Object[]> countPendingRotationHolds(@Param("now") Instant now);

    /** Linhas: status, quantidade, início mais recente. professionalId nulo = todos. */
    @Query("""
            select a.status, count(a), max(a.startAt) from Appointment a
            where a.customerId = :customerId and (:professionalId is null or a.professionalId = :professionalId)
            group by a.status
            """)
    List<Object[]> customerStatusTotals(@Param("customerId") UUID customerId,
                                        @Param("professionalId") UUID professionalId);

    /** Linhas: serviceId, quantidade de atendimentos concluídos, do mais feito para o menos. */
    @Query("""
            select a.serviceId, count(a) from Appointment a
            where a.customerId = :customerId and (:professionalId is null or a.professionalId = :professionalId)
              and a.status = com.agenda_api.appointment.AppointmentStatus.COMPLETED
            group by a.serviceId order by count(a) desc, a.serviceId
            """)
    List<Object[]> customerTopServices(@Param("customerId") UUID customerId,
                                       @Param("professionalId") UUID professionalId, Pageable pageable);

    @Query("""
            select a from Appointment a
            where a.customerId = :customerId and (:professionalId is null or a.professionalId = :professionalId)
              and a.status <> com.agenda_api.appointment.AppointmentStatus.HOLD
            order by a.startAt desc
            """)
    List<Appointment> customerHistory(@Param("customerId") UUID customerId,
                                      @Param("professionalId") UUID professionalId, Pageable pageable);

    boolean existsByCustomerIdAndProfessionalId(UUID customerId, UUID professionalId);

    /** Reservas e confirmados que ainda não terminaram: o que é cancelado quando o cliente é excluído. */
    List<Appointment> findByCustomerIdAndStatusInAndEndAtAfter(UUID customerId, Collection<AppointmentStatus> statuses,
                                                               Instant now);

    /** Concluídos sem pagamento vigente, de qualquer data, do mais antigo para o mais recente. Tenant pelo RLS. */
    @Query("""
            select a from Appointment a
            where a.status = com.agenda_api.appointment.AppointmentStatus.COMPLETED
              and (:professionalId is null or a.professionalId = :professionalId)
              and not exists (select p.id from Payment p where p.appointmentId = a.id and p.supersededAt is null)
            order by a.startAt, a.id
            """)
    List<Appointment> pendingPayments(@Param("professionalId") UUID professionalId, Pageable pageable);

    /** Uma linha: quantidade de pendentes e soma dos preços, com o mesmo critério de pendingPayments. */
    @Query("""
            select count(a), coalesce(sum(a.priceCents), 0) from Appointment a
            where a.status = com.agenda_api.appointment.AppointmentStatus.COMPLETED
              and (:professionalId is null or a.professionalId = :professionalId)
              and not exists (select p.id from Payment p where p.appointmentId = a.id and p.supersededAt is null)
            """)
    List<Object[]> pendingPaymentTotals(@Param("professionalId") UUID professionalId);
}
