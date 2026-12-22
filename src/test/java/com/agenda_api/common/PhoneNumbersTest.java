package com.agenda_api.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PhoneNumbersTest {

    @Test
    void celularBrasileiroGanhaCodigoDoPais() {
        assertEquals("+5515999990000", PhoneNumbers.normalize("(15) 99999-0000"));
        assertEquals("+551533334444", PhoneNumbers.normalize("15 3333-4444"));
    }

    @Test
    void aceitaNumeroJaComCodigoDoPais() {
        assertEquals("+5515999990000", PhoneNumbers.normalize("5515999990000"));
        assertEquals("+5515999990000", PhoneNumbers.normalize("+55 15 99999-0000"));
        assertEquals("+14155550123", PhoneNumbers.normalize("+1 415 555 0123"));
    }

    @Test
    void rejeitaNumerosInvalidos() {
        assertThrows(IllegalArgumentException.class, () -> PhoneNumbers.normalize(null));
        assertThrows(IllegalArgumentException.class, () -> PhoneNumbers.normalize("123"));
        assertThrows(IllegalArgumentException.class, () -> PhoneNumbers.normalize("abc"));
    }

    @Test
    void whatsappUsaSoOsDigitos() {
        assertEquals("5515999990000", PhoneNumbers.digitsOnly("+5515999990000"));
    }
}
