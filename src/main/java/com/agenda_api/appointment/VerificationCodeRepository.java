
package com.agenda_api.appointment;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface VerificationCodeRepository extends JpaRepository<VerificationCode, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<VerificationCode> findFirstByAppointmentIdAndConsumedAtIsNullOrderByCreatedAtDesc(
            UUID appointmentId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<VerificationCode> findFirstByPhoneAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(
            String phone,
            String purpose
    );

    long countByPhoneAndPurposeAndCreatedAtAfter(
            String phone,
            String purpose,
            Instant after
    );

    @Modifying
    @Query("UPDATE VerificationCode v SET v.consumedAt = :now WHERE v.appointmentId = :appointmentId AND v.consumedAt IS NULL")
    void consumeAllByAppointmentId(@Param("appointmentId") UUID appointmentId, @Param("now") Instant now);
}
