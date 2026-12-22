package com.agenda_api.customer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AbsenceLevelTest {

    @Test
    void semFaltasEntreNovoEMelhorNivel() {
        assertEquals(AbsenceLevel.NOVO_CLIENTE, AbsenceLevel.of(0, 0));
        assertEquals(AbsenceLevel.NUNCA_FALTA, AbsenceLevel.of(0, 1));
        assertEquals(AbsenceLevel.NUNCA_FALTA, AbsenceLevel.of(0, 20));
    }

    @Test
    void niveisPorNumeroDeFaltas() {
        assertEquals(AbsenceLevel.FALTA_RARAMENTE, AbsenceLevel.of(1, 0));
        assertEquals(AbsenceLevel.FALTA_RARAMENTE, AbsenceLevel.of(1, 9));
        assertEquals(AbsenceLevel.FALTA_AS_VEZES, AbsenceLevel.of(2, 5));
        assertEquals(AbsenceLevel.FALTA_COM_FREQUENCIA, AbsenceLevel.of(3, 5));
        assertEquals(AbsenceLevel.FALTA_COM_FREQUENCIA, AbsenceLevel.of(10, 0));
    }
}
