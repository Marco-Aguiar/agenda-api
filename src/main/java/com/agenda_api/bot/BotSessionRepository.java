package com.agenda_api.bot;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface BotSessionRepository extends JpaRepository<BotSession, UUID> {

    Optional<BotSession> findByPhone(String phone);
}
