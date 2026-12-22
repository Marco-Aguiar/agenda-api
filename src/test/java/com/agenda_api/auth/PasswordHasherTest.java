package com.agenda_api.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordHasherTest {

    @Test
    void senhaCertaConfere() {
        String hash = PasswordHasher.hash("senha-forte-123");
        assertTrue(PasswordHasher.verify("senha-forte-123", hash));
    }

    @Test
    void senhaErradaNaoConfere() {
        String hash = PasswordHasher.hash("senha-forte-123");
        assertFalse(PasswordHasher.verify("senha-forte-124", hash));
        assertFalse(PasswordHasher.verify("", hash));
    }

    @Test
    void cadaHashTemSaltPropriio() {
        String a = PasswordHasher.hash("mesma");
        String b = PasswordHasher.hash("mesma");
        assertFalse(a.equals(b));
        assertTrue(PasswordHasher.verify("mesma", a));
        assertTrue(PasswordHasher.verify("mesma", b));
    }

    @Test
    void hashMalFormadoNaoConfere() {
        assertFalse(PasswordHasher.verify("x", "lixo"));
        assertFalse(PasswordHasher.verify("x", "pbkdf2$abc$def$ghi"));
        assertEquals(true, PasswordHasher.hash("x").startsWith("pbkdf2$"));
    }
}
