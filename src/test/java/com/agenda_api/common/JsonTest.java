package com.agenda_api.common;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonTest {

    static final String WEBHOOK = """
            {"object":"whatsapp_business_account","entry":[{"changes":[{"value":{
              "metadata":{"phone_number_id":"1234567890"},
              "contacts":[{"profile":{"name":"Maria"},"wa_id":"5515999990000"}],
              "messages":[{"from":"5515999990000","type":"text","text":{"body":"amanhã 10:00 \\"ok\\""}}]}}]}]}
            """;

    @Test
    void leOWebhookDoWhatsapp() {
        Object root = Json.parse(WEBHOOK);
        assertEquals("1234567890", Json.path(root, "entry", 0, "changes", 0, "value", "metadata", "phone_number_id"));
        assertEquals("Maria", Json.path(root, "entry", 0, "changes", 0, "value", "contacts", 0, "profile", "name"));
        assertEquals("amanhã 10:00 \"ok\"",
                Json.path(root, "entry", 0, "changes", 0, "value", "messages", 0, "text", "body"));
    }

    @Test
    void caminhoInexistenteDevolveNull() {
        Object root = Json.parse("{\"a\":[1,2]}");
        assertNull(Json.path(root, "b"));
        assertNull(Json.path(root, "a", 5));
        assertNull(Json.path(root, "a", "x"));
    }

    @Test
    void tiposBasicos() {
        Object root = Json.parse("{\"n\":42,\"d\":1.5,\"t\":true,\"f\":false,\"z\":null,\"l\":[],\"o\":{}}");
        assertEquals(42L, Json.path(root, "n"));
        assertEquals(1.5, Json.path(root, "d"));
        assertEquals(Boolean.TRUE, Json.path(root, "t"));
        assertEquals(Boolean.FALSE, Json.path(root, "f"));
        assertNull(Json.path(root, "z"));
        assertTrue(Json.path(root, "l") instanceof List<?>);
        assertTrue(Json.path(root, "o") instanceof Map<?, ?>);
    }

    @Test
    void jsonInvalidoLancaErro() {
        assertThrows(IllegalArgumentException.class, () -> Json.parse("{\"a\":"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("{\"a\":1} lixo"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse(""));
    }

    @Test
    void escapaTextoParaJson() {
        assertEquals("a\\\"b\\\\c\\nd", Json.escape("a\"b\\c\nd"));
        assertEquals("Olá ção", Json.escape("Olá ção"));
    }

    @Test
    void escapeEParseSaoInversos() {
        String original = "linha 1\nlinha \"2\"\t\\fim";
        assertEquals(original, Json.parse("\"" + Json.escape(original) + "\""));
    }
}
