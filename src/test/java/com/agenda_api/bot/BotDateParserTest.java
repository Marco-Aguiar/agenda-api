package com.agenda_api.bot;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "Hoje" nestes testes é terça, 12/01/2027. */
class BotDateParserTest {

    static final LocalDate HOJE = LocalDate.of(2027, 1, 12);

    static Optional<LocalDateTime> parse(String text) {
        return BotDateParser.parse(text, HOJE);
    }

    static Optional<LocalDateTime> at(int y, int m, int d, int h, int min) {
        return Optional.of(LocalDateTime.of(y, m, d, h, min));
    }

    @Test
    void palavrasDeDia() {
        assertEquals(at(2027, 1, 13, 10, 0), parse("amanhã 10:00"));
        assertEquals(at(2027, 1, 12, 18, 0), parse("hoje 18h"));
        assertEquals(at(2027, 1, 14, 8, 15), parse("depois de amanhã 8:15"));
        assertEquals(at(2027, 1, 13, 10, 0), parse("Amanhã às 10h"));
    }

    @Test
    void diaDaSemanaEhSempreNoFuturo() {
        assertEquals(at(2027, 1, 15, 14, 30), parse("sexta 14h30"));
        assertEquals(at(2027, 1, 19, 10, 0), parse("terça 10:00")); // hoje é terça: vale a próxima
        assertEquals(at(2027, 1, 16, 9, 0), parse("sábado 9h"));
    }

    @Test
    void datasComBarra() {
        assertEquals(at(2027, 3, 15, 14, 30), parse("15/03 14h30"));
        assertEquals(at(2027, 12, 20, 11, 0), parse("20/12/2027 11:00"));
        assertEquals(at(2027, 12, 20, 11, 0), parse("20/12/27 11:00"));
    }

    @Test
    void dataQueJaPassouVaiParaOAnoSeguinte() {
        assertEquals(at(2028, 1, 10, 9, 0), parse("10/01 9:00"));
    }

    @Test
    void semDiaValeHoje() {
        assertEquals(at(2027, 1, 12, 10, 30), parse("10:30"));
    }

    @Test
    void entradasInvalidasViramVazio() {
        assertTrue(parse("amanhã").isEmpty());          // falta a hora
        assertTrue(parse("32/01 10:00").isEmpty());      // dia inexistente
        assertTrue(parse("amanhã 25:00").isEmpty());     // hora inexistente
        assertTrue(parse("amanhã 10:75").isEmpty());     // minuto inexistente
        assertTrue(parse("").isEmpty());
        assertTrue(parse("quero cortar o cabelo").isEmpty());
    }
}
