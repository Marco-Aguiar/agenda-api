package com.agenda_api.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SlugsTest {

    @Test
    void removeAcentosEPontuacao() {
        assertEquals("barbearia-do-ze", Slugs.slugify("Barbearia do Zé"));
        assertEquals("studio-bela-vida", Slugs.slugify("  Studio  Bela & Vida!! "));
    }

    @Test
    void textoVazioViraVazio() {
        assertEquals("", Slugs.slugify(null));
        assertEquals("", Slugs.slugify("###"));
    }

    @Test
    void limitaOTamanho() {
        assertEquals(60, Slugs.slugify("a".repeat(100)).length());
    }
}
