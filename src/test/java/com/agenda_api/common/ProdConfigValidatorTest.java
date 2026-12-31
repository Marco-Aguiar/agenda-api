package com.agenda_api.common;

import com.agenda_api.AgendaApiApplication;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProdConfigValidatorTest {

    private static Map<String, String> valid() {
        Map<String, String> config = new HashMap<>();
        config.put("agenda.jwt.secret", "k3Jx9QpLm2Zr8TvYb6Nw4HsGc1Fd7UaE0iOq");
        config.put("spring.datasource.password", "Vq7mXw2LpR9tKz4N");
        config.put("spring.flyway.password", "Hn5cYb8JdS3gWf6M");
        config.put("spring.data.redis.password", "Tz1pQe4RvU7xAk9L");
        config.put("agenda.whatsapp.app-id", "1029384756102938");
        config.put("agenda.whatsapp.config-id", "5647382910564738");
        config.put("agenda.whatsapp.token-encryption-key", "pZ4kW8sQ1vN6yB3tR7mX2cJ9hL5dF0gAqUeYiOwT");
        config.put("agenda.whatsapp.simulated", "false");
        config.put("agenda.whatsapp.verify-token", "Bw3nMk6VcX9zLq2P");
        config.put("agenda.whatsapp.app-secret", "9f8e7d6c5b4a39281706f5e4d3c2b1a0");
        config.put("agenda.google.client-id", "1234567890-abc.apps.googleusercontent.com");
        config.put("agenda.google.client-secret", "GOCSPX-Jr5tYh8UkL2wQa7N");
        config.put("agenda.frontend-url", "https://app.barbearia.com.br");
        config.put("agenda.google.redirect-uri", "https://api.barbearia.com.br/api/integrations/google/callback");
        config.put("agenda.cors.allowed-origins", "https://app.barbearia.com.br");
        config.put("agenda.session.cookie-secure", "true");
        return config;
    }

    @Test
    void configuracaoCompletaPassa() {
        assertThat(ProdConfigValidator.problems(valid()::get)).isEmpty();
    }

    @Test
    void semNenhumSegredoListaTodos() {
        List<String> problems = ProdConfigValidator.problems(name -> null);

        assertThat(problems).hasSize(valid().size());
        assertThat(problems).allMatch(p -> p.endsWith(": obrigatório"));
    }

    @Test
    void cadaSegredoAusenteImpedeASubida() {
        for (String name : valid().keySet()) {
            Map<String, String> config = valid();
            config.put(name, " ");
            assertThat(ProdConfigValidator.problems(config::get)).as(name).singleElement().asString().startsWith(name);
        }
    }

    @Test
    void recusaPadroesDeDesenvolvimentoSemVazarOValor() {
        Map<String, String> config = valid();
        config.put("agenda.jwt.secret", "dev-only-secret-change-me-in-production-please");
        config.put("spring.datasource.password", "agenda_app");
        config.put("spring.flyway.password", "agenda_owner-agenda_owner");
        config.put("agenda.whatsapp.verify-token", "troque-por-um-valor-aleatorio");

        List<String> problems = ProdConfigValidator.problems(config::get);

        assertThat(problems).hasSize(4);
        assertThat(String.join("\n", problems)).doesNotContain("dev-only", "agenda_owner-", "troque-por");
    }

    @Test
    void recusaUrlInseguraOuLocalECorsAberto() {
        Map<String, String> config = valid();
        config.put("agenda.frontend-url", "http://app.barbearia.com.br");
        config.put("agenda.google.redirect-uri", "https://localhost:8080/api/integrations/google/callback");
        config.put("agenda.cors.allowed-origins", "https://app.barbearia.com.br,*");

        assertThat(ProdConfigValidator.problems(config::get)).hasSize(3);
    }

    /** Sem as credenciais do app Meta ou com o modo simulado ligado, produção não sobe. */
    @Test
    void recusaWhatsAppSimuladoOuSemAppMetaEmProducao() {
        Map<String, String> config = valid();
        config.put("agenda.whatsapp.simulated", "true");
        config.remove("agenda.whatsapp.app-id");
        config.remove("agenda.whatsapp.token-encryption-key");

        assertThat(ProdConfigValidator.problems(config::get)).containsExactlyInAnyOrder(
                "agenda.whatsapp.simulated: precisa ser false em produção",
                "agenda.whatsapp.app-id: obrigatório",
                "agenda.whatsapp.token-encryption-key: obrigatório");
    }

    @Test
    void recusaCookieDeSessaoSemSecure() {
        Map<String, String> config = valid();
        config.put("agenda.session.cookie-secure", "false");

        assertThat(ProdConfigValidator.problems(config::get)).singleElement().asString()
                .startsWith("agenda.session.cookie-secure");
    }

    /** Sobe a aplicação de verdade no perfil prod só com os padrões de desenvolvimento: tem de recusar antes de tocar no banco. */
    @Test
    void aplicacaoNaoSobeEmProducaoSemSegredos() {
        assertThatThrownBy(() -> AgendaApiApplication.application().run(
                "--spring.profiles.active=prod", "--spring.main.banner-mode=off",
                "--agenda.jwt.secret=", "--agenda.whatsapp.app-id=", "--agenda.google.client-secret="))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Configuração de produção inválida")
                .hasMessageContaining("agenda.jwt.secret")
                .hasMessageContaining("spring.datasource.password")
                .hasMessageContaining("agenda.whatsapp.app-id")
                .hasMessageContaining("agenda.cors.allowed-origins");
    }
}
