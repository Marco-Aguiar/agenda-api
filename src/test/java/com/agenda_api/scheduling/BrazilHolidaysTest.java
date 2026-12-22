package com.agenda_api.scheduling;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrazilHolidaysTest {

    @Test
    void feriadosFixos() {
        for (String d : new String[]{"2027-01-01", "2027-04-21", "2027-05-01", "2027-09-07", "2027-10-12",
                "2027-11-02", "2027-11-15", "2027-11-20", "2027-12-25"}) {
            assertTrue(BrazilHolidays.isNationalHoliday(LocalDate.parse(d)));
        }
    }

    @Test
    void sextaFeiraSantaMuda() {
        assertTrue(BrazilHolidays.isNationalHoliday(LocalDate.of(2025, 4, 18)));
        assertTrue(BrazilHolidays.isNationalHoliday(LocalDate.of(2026, 4, 3)));
        assertTrue(BrazilHolidays.isNationalHoliday(LocalDate.of(2027, 3, 26)));
        assertTrue(BrazilHolidays.isNationalHoliday(LocalDate.of(2028, 4, 14)));
    }

    @Test
    void diaComumNaoEhFeriado() {
        assertFalse(BrazilHolidays.isNationalHoliday(LocalDate.of(2027, 9, 8)));
        assertFalse(BrazilHolidays.isNationalHoliday(LocalDate.of(2027, 3, 25)));
        // Carnaval e Corpus Christi são ponto facultativo
        assertFalse(BrazilHolidays.isNationalHoliday(LocalDate.of(2027, 2, 9)));
    }

    @Test
    void pascoa() {
        assertEquals(LocalDate.of(2025, 4, 20), BrazilHolidays.easter(2025));
        assertEquals(LocalDate.of(2026, 4, 5), BrazilHolidays.easter(2026));
        assertEquals(LocalDate.of(2027, 3, 28), BrazilHolidays.easter(2027));
        assertEquals(LocalDate.of(2028, 4, 16), BrazilHolidays.easter(2028));
    }
}
