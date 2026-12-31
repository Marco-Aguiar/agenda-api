package com.agenda_api.whatsapp;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface WhatsAppConnectionRepository extends JpaRepository<WhatsAppConnection, UUID> {
}
