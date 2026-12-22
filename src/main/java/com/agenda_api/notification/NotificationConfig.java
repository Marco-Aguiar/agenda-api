package com.agenda_api.notification;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class NotificationConfig {

    /** Sem agenda.whatsapp.token, as mensagens só vão para o log. */
    @Bean
    WhatsAppClient whatsAppClient(@Value("${agenda.whatsapp.token:}") String token,
                                  @Value("${agenda.whatsapp.api-version:v21.0}") String apiVersion) {
        return token.isBlank() ? new LoggingWhatsAppClient() : new CloudWhatsAppClient(token, apiVersion);
    }

    @Bean
    EmailSender emailSender() {
        return new LoggingEmailSender();
    }
}
