package com.agenda_api.common;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * No perfil prod, impede a subida com segredo ausente, fraco ou de desenvolvimento e com URL pública
 * insegura. Roda antes de qualquer bean, e a mensagem cita só o nome da propriedade, nunca o valor.
 */
public class ProdConfigValidator implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    private static final List<String> PLACEHOLDER_MARKS =
            List.of("troque", "change", "example", "exemplo", "dev-", "agenda_app", "agenda_owner");

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        Environment env = context.getEnvironment();
        if (!env.matchesProfiles("prod")) return;
        List<String> problems = problems(env::getProperty);
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Configuração de produção inválida:\n - " + String.join("\n - ", problems));
        }
    }

    static List<String> problems(Function<String, String> property) {
        List<String> problems = new ArrayList<>();
        secret(problems, property, "agenda.jwt.secret", 32);
        secret(problems, property, "spring.datasource.password", 16);
        secret(problems, property, "spring.flyway.password", 16);
        secret(problems, property, "spring.data.redis.password", 16);
        secret(problems, property, "agenda.whatsapp.app-id", 5);
        secret(problems, property, "agenda.whatsapp.config-id", 5);
        secret(problems, property, "agenda.whatsapp.token-encryption-key", 32);
        secret(problems, property, "agenda.whatsapp.verify-token", 16);
        secret(problems, property, "agenda.whatsapp.app-secret", 16);
        secret(problems, property, "agenda.google.client-id", 8);
        secret(problems, property, "agenda.google.client-secret", 16);
        publicUrl(problems, "agenda.frontend-url", property.apply("agenda.frontend-url"));
        publicUrl(problems, "agenda.google.redirect-uri", property.apply("agenda.google.redirect-uri"));
        String cookieSecure = property.apply("agenda.session.cookie-secure");
        if (cookieSecure == null || cookieSecure.isBlank()) {
            problems.add("agenda.session.cookie-secure: obrigatório");
        } else if (!"true".equals(cookieSecure.trim())) {
            problems.add("agenda.session.cookie-secure: precisa ser true em produção");
        }
        String simulated = property.apply("agenda.whatsapp.simulated");
        if (simulated == null || simulated.isBlank()) {
            problems.add("agenda.whatsapp.simulated: obrigatório");
        } else if (!"false".equals(simulated.trim())) {
            problems.add("agenda.whatsapp.simulated: precisa ser false em produção");
        }
        String origins = property.apply("agenda.cors.allowed-origins");
        if (origins == null || origins.isBlank()) {
            problems.add("agenda.cors.allowed-origins: obrigatório");
        } else {
            for (String origin : origins.split(",")) publicUrl(problems, "agenda.cors.allowed-origins", origin.trim());
        }
        return problems;
    }

    private static void secret(List<String> problems, Function<String, String> property, String name, int minLength) {
        String value = property.apply(name);
        if (value == null || value.isBlank()) {
            problems.add(name + ": obrigatório");
        } else if (value.length() < minLength) {
            problems.add(name + ": precisa ter pelo menos " + minLength + " caracteres");
        } else if (PLACEHOLDER_MARKS.stream().anyMatch(value.toLowerCase()::contains)) {
            problems.add(name + ": parece valor de exemplo ou de desenvolvimento");
        }
    }

    private static void publicUrl(List<String> problems, String name, String value) {
        if (value == null || value.isBlank()) {
            problems.add(name + ": obrigatório");
            return;
        }
        String host;
        try {
            URI uri = URI.create(value);
            host = "https".equals(uri.getScheme()) ? uri.getHost() : null;
        } catch (IllegalArgumentException e) {
            host = null;
        }
        if (host == null || host.equals("localhost") || host.startsWith("127.") || host.endsWith(".example")
                || host.endsWith("example.com")) {
            problems.add(name + ": precisa ser uma URL https de um domínio público real");
        }
    }
}
