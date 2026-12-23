package com.agenda_api.notification;

import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** O "sino" de notificações do painel. */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    public record NotificationView(UUID id, String type, String message, UUID appointmentId, Instant createdAt,
                                   Instant readAt) {}

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    @GetMapping
    public List<NotificationView> mine() {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        return service.panelFor(me.subjectId()).stream()
                .map(n -> new NotificationView(n.getId(), n.getType(), n.getMessage(), n.getAppointmentId(),
                        n.getCreatedAt(), n.getReadAt())).toList();
    }

    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@PathVariable UUID id) {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        service.markRead(me.subjectId(), id);
    }
}
