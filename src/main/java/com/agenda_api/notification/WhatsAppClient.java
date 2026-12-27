package com.agenda_api.notification;

import java.util.List;

/** Envio de mensagens de texto pelo WhatsApp. */
public interface WhatsAppClient {

    /**
     * @param phoneNumberId id do número do WhatsApp Business do estabelecimento (painel da Meta)
     * @param toE164        destinatário, por exemplo +5515999990000
     */
    void sendText(String phoneNumberId, String toE164, String text);

    /**
     * Envia template aprovado pela Meta.
     *
     * @param authentication true para template de autenticação com botão de copiar código;
     *                       nesse caso o primeiro parâmetro também vai no botão
     */
    void sendTemplate(String phoneNumberId, String toE164, String templateName,
                      String languageCode, List<String> parameters, boolean authentication);
}
