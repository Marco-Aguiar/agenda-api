package com.agenda_api.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/** Não envia nada: só registra no log. É o padrão em desenvolvimento, quando não há token da Meta. */
public class LoggingWhatsAppClient implements WhatsAppClient {

    private static final Logger log = LoggerFactory.getLogger(LoggingWhatsAppClient.class);

    @Override
    public void sendText(String phoneNumberId, String toE164, String text) {
        log.info("[WhatsApp simulado] para {} (número {}): {}", toE164, phoneNumberId, text);
    }

    @Override
    public void sendTemplate(String phoneNumberId, String toE164, String templateName,
                             String languageCode, List<String> parameters, boolean authentication) {
        // Não registrar parâmetros: template de autenticação contém o código.
        log.info("[WhatsApp simulado] template {} ({}) para {} (número {})",
                templateName, languageCode, toE164, phoneNumberId);
    }
}
