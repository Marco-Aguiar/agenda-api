package com.agenda_api.bot;

/**
 * Impede que o mesmo evento do WhatsApp seja processado duas vezes.
 *
 * A Meta pode reenviar o webhook. A primeira chamada reserva o id da
 * mensagem; duplicatas são ignoradas. Se o processamento falhar, a reserva
 * é liberada para permitir uma nova tentativa legítima.
 */
public interface WhatsAppMessageDeduplicator {

    boolean claim(String messageId);

    void release(String messageId);
}
