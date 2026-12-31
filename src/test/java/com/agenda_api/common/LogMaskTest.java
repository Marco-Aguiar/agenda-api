package com.agenda_api.common;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.agenda_api.notification.LoggingEmailSender;
import com.agenda_api.notification.LoggingWhatsAppClient;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class LogMaskTest {

    private static final String PHONE = "+5511999990001";
    private static final String CODE = "482913";
    private static final String TOKEN = "f3a9c1e7b5d2486f90a1c3e5b7d9f1a3c5e7b9d1";

    @Test
    void mascaraTelefoneEEmail() {
        assertThat(LogMask.phone(PHONE)).isEqualTo("***0001");
        assertThat(LogMask.email("maria.silva@dominio.com")).isEqualTo("m***@dominio.com");
    }

    @Test
    void limpaTextoLivreMasPreservaIdsECodigosDeErro() {
        String jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2lnbmF0dXJl";
        String id = "0b0e5a52-7d0f-4a7e-9a55-0d4b2f6f1c11";
        String clean = LogMask.scrub("WhatsApp respondeu 400 (131026) para 5511999990001, maria@dominio.com, "
                + jwt + ", " + TOKEN + ", notificação " + id);

        assertThat(clean).doesNotContain("5511999990001", "maria@", jwt, TOKEN);
        assertThat(clean).contains("400", "131026", id);
    }

    @Test
    void simuladoresEmProducaoNaoExpoemCodigoTokenNemTelefone() {
        String logged = capture(() -> {
            new LoggingWhatsAppClient(true).sendText("1055", PHONE, "Seu código é " + CODE);
            new LoggingWhatsAppClient(true).sendTemplate("1055", PHONE, "codigo_verificacao", "pt_BR", List.of(CODE), true);
            new LoggingEmailSender(true).send("maria@dominio.com", "Redefinição de senha",
                    "https://app/reset?token=" + TOKEN);
        });

        assertThat(logged).contains("simulado").doesNotContain(PHONE, CODE, TOKEN, "maria@");
    }

    @Test
    void simuladorEmDesenvolvimentoMostraOCodigoMasNuncaOTelefone() {
        String logged = capture(() -> new LoggingWhatsAppClient(false).sendText("1055", PHONE, "Seu código é " + CODE));

        assertThat(logged).contains(CODE).doesNotContain(PHONE);
    }

    private static String capture(Runnable action) {
        Logger root = (Logger) LoggerFactory.getLogger("com.agenda_api.notification");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
        try {
            action.run();
        } finally {
            root.detachAppender(appender);
        }
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).collect(Collectors.joining("\n"));
    }
}
