package com.agenda_api.notification;

import com.agenda_api.common.LogMask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Só registra no log. Troque por uma implementação SMTP quando precisar de e-mail de verdade. */
public class LoggingEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingEmailSender.class);

    private final boolean hideContent;

    /** hideContent (produção): o corpo traz link com token de redefinição e nunca vai para o log. */
    public LoggingEmailSender(boolean hideContent) {
        this.hideContent = hideContent;
    }

    @Override
    public void send(String to, String subject, String body) {
        log.info("[E-mail simulado] para {}: {} - {}", LogMask.email(to), subject,
                hideContent ? "(conteúdo omitido)" : body);
    }
}
