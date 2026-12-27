package com.agenda_api.notification;

import com.agenda_api.common.Json;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CloudWhatsAppClientTest {

    @Test
    void montaTemplateDeAutenticacaoComCodigoNoCorpoENoBotao() {
        String body = CloudWhatsAppClient.templateBody(
                "+5515999990000",
                "codigo_verificacao",
                "pt_BR",
                List.of("123456"),
                true);

        Object root = Json.parse(body);
        assertEquals("template", Json.path(root, "type"));
        assertEquals("codigo_verificacao", Json.path(root, "template", "name"));
        assertEquals("pt_BR", Json.path(root, "template", "language", "code"));
        assertEquals("123456", Json.path(root, "template", "components", 0, "parameters", 0, "text"));
        assertEquals("button", Json.path(root, "template", "components", 1, "type"));
        assertEquals("url", Json.path(root, "template", "components", 1, "sub_type"));
        assertEquals("123456", Json.path(root, "template", "components", 1, "parameters", 0, "text"));
    }

    @Test
    void montaTemplateUtilitarioComParametrosNaOrdem() {
        String body = CloudWhatsAppClient.templateBody(
                "+5515999990000",
                "lembrete_agendamento",
                "pt_BR",
                List.of("Corte", "Marco", "28/12 às 10:00"),
                false);

        Object root = Json.parse(body);
        List<?> components = (List<?>) Json.path(root, "template", "components");
        assertEquals(1, components.size());
        assertEquals("Corte", Json.path(root, "template", "components", 0, "parameters", 0, "text"));
        assertEquals("Marco", Json.path(root, "template", "components", 0, "parameters", 1, "text"));
        assertEquals("28/12 às 10:00", Json.path(root, "template", "components", 0, "parameters", 2, "text"));
    }

    @Test
    void escapaParametrosSemQuebrarJson() {
        String body = CloudWhatsAppClient.templateBody(
                "+5515999990000",
                "aviso",
                "pt_BR",
                List.of("Loja \"Central\"\nSorocaba"),
                false);

        Object root = Json.parse(body);
        assertTrue(root instanceof Map<?, ?>);
        assertEquals("Loja \"Central\"\nSorocaba",
                Json.path(root, "template", "components", 0, "parameters", 0, "text"));
    }

    @Test
    void templateSemNomeEhRejeitado() {
        assertThrows(IllegalStateException.class, () -> CloudWhatsAppClient.templateBody(
                "+5515999990000", "", "pt_BR", List.of("123456"), true));
    }
}
