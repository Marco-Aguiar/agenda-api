package com.agenda_api.notification;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.mail.javamail.JavaMailSender;

@Configuration(proxyBeanMethods = false)
class NotificationConfig {

    @Bean
    EmailSender emailSender(@Autowired(required = false) JavaMailSender mail,
                            @Value("${agenda.mail.from:noreply@agenda.app}") String from,
                            @Value("${spring.mail.host:}") String host,
                            Environment env) {
        // SPRING_MAIL_HOST vazio (como chega pelo docker compose) também conta como "sem SMTP".
        return mail != null && !host.isBlank() ? new SmtpEmailSender(mail, from) : new LoggingEmailSender(env.matchesProfiles("prod"));
    }
}
