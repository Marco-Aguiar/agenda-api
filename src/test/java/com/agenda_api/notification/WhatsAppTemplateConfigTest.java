package com.agenda_api.notification;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WhatsAppTemplateConfigTest {

    @Test
    void resolveNomeConfiguradoPorChaveInterna() {
        WhatsAppTemplateConfig config = new WhatsAppTemplateConfig(
                "pt_BR",
                "codigo_verificacao",
                "agendamento_confirmado",
                "lembrete_agendamento",
                "agendamento_cancelado_loja",
                "agendamento_cancelado_cliente",
                "agendamento_remarcado",
                "cliente_bloqueado",
                "equipe_novo_agendamento",
                "equipe_cancelamento_cliente",
                "equipe_remarcacao_cliente");

        assertEquals("pt_BR", config.language());
        assertEquals("codigo_verificacao", config.templateName(WhatsAppTemplateConfig.VERIFICATION_CODE));
        assertEquals("lembrete_agendamento", config.templateName(WhatsAppTemplateConfig.BOOKING_REMINDER));
        assertEquals("equipe_novo_agendamento", config.templateName(WhatsAppTemplateConfig.STAFF_BOOKING_CREATED));
    }

    @Test
    void templateNaoConfiguradoFalhaExplicitamente() {
        WhatsAppTemplateConfig config = new WhatsAppTemplateConfig(
                "pt_BR", "", "", "", "", "", "", "", "", "", "");

        assertThrows(IllegalStateException.class,
                () -> config.templateName(WhatsAppTemplateConfig.BOOKING_CONFIRMED));
    }
}
