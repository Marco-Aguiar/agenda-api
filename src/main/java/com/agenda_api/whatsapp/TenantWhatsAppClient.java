package com.agenda_api.whatsapp;

import com.agenda_api.notification.CloudWhatsAppClient;
import com.agenda_api.notification.LoggingWhatsAppClient;
import com.agenda_api.notification.WhatsAppClient;
import com.agenda_api.whatsapp.WhatsAppConnectionService.Credentials;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.Consumer;

/**
 * Envia com o token e o número do estabelecimento atual: não existe token global.
 * No modo simulado nada sai de verdade, só vai para o log. Fora dele, sem conexão ativa o envio falha
 * (e a notificação fica para nova tentativa) em vez de fingir que enviou.
 */
@Component
class TenantWhatsAppClient implements WhatsAppClient {

    private final WhatsAppConnectionService connections;
    private final MetaConfig config;
    private final CloudWhatsAppClient cloud;
    private final LoggingWhatsAppClient simulated;

    TenantWhatsAppClient(WhatsAppConnectionService connections, MetaConfig config, Environment env) {
        this.connections = connections;
        this.config = config;
        this.cloud = new CloudWhatsAppClient(config.graphUrl(), config.apiVersion());
        this.simulated = new LoggingWhatsAppClient(env.matchesProfiles("prod"));
    }

    @Override
    public void sendText(String toE164, String text) {
        if (config.mode() == MetaConfig.Mode.SIMULATED) simulated.sendText(toE164, text);
        else real(c -> cloud.sendText(c.token(), c.phoneNumberId(), toE164, text));
    }

    @Override
    public void sendTemplate(String toE164, String templateName, String languageCode, List<String> parameters,
                             boolean authentication) {
        if (config.mode() == MetaConfig.Mode.SIMULATED) {
            simulated.sendTemplate(toE164, templateName, languageCode, parameters, authentication);
        } else {
            real(c -> cloud.sendTemplate(c.token(), c.phoneNumberId(), toE164, templateName, languageCode, parameters,
                    authentication));
        }
    }

    private void real(Consumer<Credentials> send) {
        Credentials credentials = connections.credentials()
                .orElseThrow(() -> new IllegalStateException("WhatsApp do estabelecimento não está conectado"));
        try {
            send.accept(credentials);
        } catch (CloudWhatsAppClient.CredentialRejected e) {
            connections.markCredentialRejected();
            throw e;
        }
    }
}
