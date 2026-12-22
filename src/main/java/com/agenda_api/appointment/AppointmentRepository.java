package com.agenda_api.appointment;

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

    boolean existsByCustomerIdAndProfessionalId(UUID customerId, UUID professionalId);
}
