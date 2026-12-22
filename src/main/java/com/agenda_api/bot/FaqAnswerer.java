package com.agenda_api.bot;

/** Responde dúvidas dos clientes. A implementação padrão usa regras simples sobre os dados cadastrados. */
public interface FaqAnswerer {

    String answer(String question);
}
