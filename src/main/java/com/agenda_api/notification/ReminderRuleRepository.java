package com.agenda_api.notification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ReminderRuleRepository extends JpaRepository<ReminderRule, UUID> {}
