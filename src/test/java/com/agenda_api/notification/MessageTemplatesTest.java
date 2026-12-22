package com.agenda_api.notification;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageTemplatesTest {

    static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

    @Test
    void dataNoFusoDoEstabelecimento() {
        assertEquals("12/01 às 10:00", MessageTemplates.when(Instant.parse("2027-01-12T13:00:00Z"), SP));
    }

    @Test
    void dinheiroEmReais() {
        assertEquals("R$ 40,00", MessageTemplates.money(4000));
        assertEquals("R$ 7,50", MessageTemplates.money(750));
    }

    @Test
    void codigoDeVerificacao() {
        assertTrue(MessageTemplates.verificationCode("123456").contains("123456"));
    }

    @Test
    void cancelamentoPeloEstabelecimentoOfereceHorarios() {
        String com = MessageTemplates.cancelledByStaff("Barbearia X", "Corte", "12/01 às 10:00",
                List.of("12/01 às 10:30", "12/01 às 11:00"));
        assertTrue(com.contains("12/01 às 10:30, 12/01 às 11:00"));
        assertFalse(MessageTemplates.cancelledByStaff("Barbearia X", "Corte", "12/01 às 10:00", List.of())
                .contains("Horários disponíveis"));
    }

    @Test
    void avisoDeCancelamentoTardioMencionaAFalta() {
        assertTrue(MessageTemplates.staffCancelledByCustomer("Maria", "Corte", "12/01 às 10:00", true).contains("falta"));
        assertFalse(MessageTemplates.staffCancelledByCustomer("Maria", "Corte", "12/01 às 10:00", false).contains("falta"));
    }
}
