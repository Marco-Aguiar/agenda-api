package com.agenda_api.notification;

import com.agenda_api.common.LogMask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/** Não envia nada: só registra no log. É o modo simulado (agenda.whatsapp.simulated=true). */
public class LoggingWhatsAppClient implements WhatsAppClient {

    private static final Logger log = LoggerFactory.getLogger(LoggingWhatsAppClient.class);

    private final boolean hideContent;

    /** hideContent (produção): o texto pode trazer código de verificação e nunca vai para o log. */
    public LoggingWhatsAppClient(boolean hideContent) {
        this.hideContent = hideContent;
    }

    @Override
    public void sendText(String toE164, String text) {
        log.info("[WhatsApp simulado] para {}: {}", LogMask.phone(toE164),
                hideContent ? "(conteúdo omitido)" : text);
    }

    @Override
    public void sendTemplate(String toE164, String templateName,
                             String languageCode, List<String> parameters, boolean authentication) {
        // Não registrar parâmetros: template de autenticação contém o código.
        log.info("[WhatsApp simulado] template {} ({}) para {}",
                templateName, languageCode, LogMask.phone(toE164));
    }
}
