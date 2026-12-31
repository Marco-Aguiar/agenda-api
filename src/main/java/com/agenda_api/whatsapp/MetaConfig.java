package com.agenda_api.whatsapp;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Credenciais do app Meta (Embedded Signup), sempre vindas do ambiente.
 *
 * SIMULATED é explícito (agenda.whatsapp.simulated=true) e vence qualquer credencial: nada é enviado de
 * verdade. Sem simulação e sem credenciais completas o modo é UNAVAILABLE: conectar e enviar falham com
 * mensagem clara. Em produção o ProdConfigValidator só deixa subir em REAL.
 */
@Component
public class MetaConfig {

    public enum Mode { REAL, SIMULATED, UNAVAILABLE }

    private final String appId;
    private final String appSecret;
    private final String configId;
    private final String apiVersion;
    private final String graphUrl;
    private final String tokenKey;
    private final boolean simulated;

    public MetaConfig(@Value("${agenda.whatsapp.app-id:}") String appId,
                      @Value("${agenda.whatsapp.app-secret:}") String appSecret,
                      @Value("${agenda.whatsapp.config-id:}") String configId,
                      @Value("${agenda.whatsapp.api-version:v21.0}") String apiVersion,
                      @Value("${agenda.whatsapp.graph-url:https://graph.facebook.com}") String graphUrl,
                      @Value("${agenda.whatsapp.token-encryption-key:}") String tokenKey,
                      @Value("${agenda.whatsapp.simulated:false}") boolean simulated) {
        this.appId = appId.trim();
        this.appSecret = appSecret.trim();
        this.configId = configId.trim();
        this.apiVersion = apiVersion.trim();
        this.graphUrl = graphUrl.trim();
        this.tokenKey = tokenKey.trim();
        this.simulated = simulated;
        LoggerFactory.getLogger(MetaConfig.class).info("WhatsApp em modo {}{}", mode(),
                mode() == Mode.REAL ? "" : " (nenhuma mensagem real é enviada)");
    }

    public Mode mode() {
        if (simulated) return Mode.SIMULATED;
        return appId.isEmpty() || appSecret.isEmpty() || tokenKey.isEmpty() ? Mode.UNAVAILABLE : Mode.REAL;
    }

    public String appId() { return appId; }
    public String configId() { return configId; }
    public String apiVersion() { return apiVersion; }
    public String graphUrl() { return graphUrl; }
    String appSecret() { return appSecret; }
    String tokenKey() { return tokenKey; }
}
