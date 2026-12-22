package com.agenda_api.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Só registra no log. Troque por uma implementação SMTP quando precisar de e-mail de verdade. */
public class LoggingEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingEmailSender.class);

    @Override
    public void send(String to, String subject, String body) {
        log.info("[E-mail simulado] para {}: {} - {}", to, subject, body);
    }
}
