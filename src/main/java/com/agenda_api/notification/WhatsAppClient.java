package com.agenda_api.notification;

/** Envio de mensagens de texto pelo WhatsApp. */
public interface WhatsAppClient {

    /**
     * @param phoneNumberId id do número do WhatsApp Business do estabelecimento (painel da Meta)
     * @param toE164        destinatário, por exemplo +5515999990000
     */
    void sendText(String phoneNumberId, String toE164, String text);
}
