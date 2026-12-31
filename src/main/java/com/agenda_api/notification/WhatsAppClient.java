package com.agenda_api.notification;

import java.util.List;

/** Envio de mensagens pelo WhatsApp do estabelecimento atual (TenantContext). */
public interface WhatsAppClient {

    /**
     * @param toE164 destinatário, por exemplo +5515999990000
     */
    void sendText(String toE164, String text);

    /**
     * Envia template aprovado pela Meta.
     *
     * @param authentication true para template de autenticação com botão de copiar código;
     *                       nesse caso o primeiro parâmetro também vai no botão
     */
    void sendTemplate(String toE164, String templateName,
                      String languageCode, List<String> parameters, boolean authentication);
}
