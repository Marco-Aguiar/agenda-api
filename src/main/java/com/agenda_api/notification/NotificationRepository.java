package com.agenda_api.notification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    List<Notification> findTop50ByStatusAndScheduledForLessThanEqualOrderByScheduledForAsc(NotificationStatus status,
                                                                                         Instant now);

    List<Notification> findTop50ByRecipientUserIdAndChannelOrderByCreatedAtDesc(UUID userId,
                                                                                NotificationChannel channel);

    boolean existsByAppointmentIdAndType(UUID appointmentId, String type);
}
