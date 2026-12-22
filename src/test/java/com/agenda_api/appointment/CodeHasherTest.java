package com.agenda_api.appointment;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CodeHasherTest {

    @Test
    void codigoTemSeisDigitos() {
        for (int i = 0; i < 200; i++) {
            String code = CodeHasher.newCode();
            assertEquals(6, code.length());
            assertTrue(code.matches("\\d{6}"));
        }
    }

    @Test
    void hashConfereSoComOCodigoECelularCertos() {
        String hash = CodeHasher.hash("123456", "+5515999990000");
        assertTrue(CodeHasher.matches("123456", "+5515999990000", hash));
        assertFalse(CodeHasher.matches("123457", "+5515999990000", hash));
        assertFalse(CodeHasher.matches("123456", "+5515999990001", hash));
    }

    @Test
    void hashNaoContemOCodigo() {
        assertFalse(CodeHasher.hash("123456", "+5515999990000").contains("123456"));
    }
}
