package com.agenda_api.bot;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SessionDataTest {

    @Test
    void guardaERecuperaValores() {
        SessionData data = new SessionData();
        data.put("item", "abc");
        data.put("texto", "a b=c&d\nlinha 2 ção");
        SessionData back = SessionData.decode(data.encode());
        assertEquals("abc", back.get("item"));
        assertEquals("a b=c&d\nlinha 2 ção", back.get("texto"));
        assertNull(back.get("outro"));
    }

    @Test
    void listasComSeparador() {
        SessionData data = new SessionData();
        data.putList("list", List.of("u1", "u2", "u3"), ",");
        data.putList("opts", List.of("p1|2027-01-12T13:00:00Z", "p2|2027-01-12T13:30:00Z"), ";");
        SessionData back = SessionData.decode(data.encode());
        assertEquals(List.of("u1", "u2", "u3"), back.getList("list", ","));
        assertEquals(List.of("p1|2027-01-12T13:00:00Z", "p2|2027-01-12T13:30:00Z"), back.getList("opts", ";"));
        assertEquals(List.of(), back.getList("nada", ","));
    }

    @Test
    void textoVazioOuNuloViraSessaoVazia() {
        assertFalse(SessionData.decode("").has("x"));
        assertFalse(SessionData.decode(null).has("x"));
    }

    @Test
    void limpar() {
        SessionData data = new SessionData();
        data.put("a", "1");
        assertTrue(data.has("a"));
        data.clear();
        assertFalse(data.has("a"));
        assertEquals("", data.encode());
    }
}
