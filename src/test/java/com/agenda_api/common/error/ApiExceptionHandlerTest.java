package com.agenda_api.common.error;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.HttpRequestMethodNotSupportedException;

import static org.assertj.core.api.Assertions.assertThat;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void erroInesperadoViraRespostaGenericaELogComStacktraceERequestId() {
        Logger logger = (Logger) LoggerFactory.getLogger(ApiExceptionHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        MDC.put("requestId", "req-123");
        try {
            var response = handler.handleUnexpected(new IllegalStateException("tabela interna users quebrou"));

            assertThat(response.getStatusCode().value()).isEqualTo(500);
            assertThat(response.getBody().error()).doesNotContain("users", "IllegalState");
        } finally {
            MDC.remove("requestId");
            logger.detachAppender(appender);
        }

        ILoggingEvent event = appender.list.getFirst();
        assertThat(event.getLevel()).isEqualTo(Level.ERROR);
        assertThat(event.getThrowableProxy().getMessage()).contains("tabela interna");
        assertThat(event.getMDCPropertyMap()).containsEntry("requestId", "req-123");
    }

    @Test
    void erroDeClienteDoSpringMantemOStatusENaoPoluiOLog() {
        var response = handler.handleUnexpected(new HttpRequestMethodNotSupportedException("TRACE"));

        assertThat(response.getStatusCode().value()).isEqualTo(405);
        assertThat(response.getBody().error()).isEqualTo("Método não permitido");
    }
}
