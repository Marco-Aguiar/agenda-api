package com.agenda_api.whatsapp;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface WhatsAppTemplateRepository extends JpaRepository<WhatsAppTemplate, UUID> {

    List<WhatsAppTemplate> findAllByOrderByTemplateKeyAsc();
}
