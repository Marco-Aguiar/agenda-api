package com.agenda_api.notification;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;

@Configuration(proxyBeanMethods = false)
class NotificationConfig {

    /** Sem agenda.whatsapp.token, as mensagens só vão para o log. */
    @Bean
    WhatsAppClient whatsAppClient(@Value("${agenda.whatsapp.token:}") String token,
                                  @Value("${agenda.whatsapp.api-version:v21.0}") String apiVersion) {
        return token.isBlank() ? new LoggingWhatsAppClient() : new CloudWhatsAppClient(token, apiVersion);
    }

    @Bean
    EmailSender emailSender(@Autowired(required = false) JavaMailSender mail,
                            @Value("${agenda.mail.from:noreply@agenda.app}") String from) {
        return mail != null ? new SmtpEmailSender(mail, from) : new LoggingEmailSender();
    }
}
