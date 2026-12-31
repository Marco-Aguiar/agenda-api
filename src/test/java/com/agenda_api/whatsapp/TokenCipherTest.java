package com.agenda_api.whatsapp;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TokenCipherTest {

    private static final String KEY = "chave-de-teste-com-mais-de-32-caracteres-0001";
    private static final String TOKEN = "EAAGm0PX4ZCpsBAKq7mXw2LpR9tKz4N";

    @Test
    void cifraDeFormaDiferenteACadaVezEDecifraComAMesmaChave() {
        String first = TokenCipher.encrypt(KEY, TOKEN), second = TokenCipher.encrypt(KEY, TOKEN);

        assertThat(first).isNotEqualTo(second).doesNotContain(TOKEN);
        assertThat(TokenCipher.decrypt(KEY, first)).isEqualTo(TOKEN);
        assertThat(TokenCipher.decrypt(KEY, second)).isEqualTo(TOKEN);
    }

    @Test
    void chaveErradaDadoAdulteradoOuChaveAusenteFalhamSemVazarNada() {
        String encrypted = TokenCipher.encrypt(KEY, TOKEN);

        assertThatThrownBy(() -> TokenCipher.decrypt(KEY + "x", encrypted)).isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining(TOKEN).hasNoCause();
        assertThatThrownBy(() -> TokenCipher.decrypt(KEY, "A" + encrypted.substring(1))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> TokenCipher.encrypt(" ", TOKEN)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void modoSoEhRealComCredenciaisCompletasESimuladoSempreVence() {
        assertThat(config("123456", "segredo", "chave", false).mode()).isEqualTo(MetaConfig.Mode.REAL);
        assertThat(config("123456", "segredo", "chave", true).mode()).isEqualTo(MetaConfig.Mode.SIMULATED);
        assertThat(config("", "", "", true).mode()).isEqualTo(MetaConfig.Mode.SIMULATED);
        assertThat(config("", "segredo", "chave", false).mode()).isEqualTo(MetaConfig.Mode.UNAVAILABLE);
        assertThat(config("123456", "", "chave", false).mode()).isEqualTo(MetaConfig.Mode.UNAVAILABLE);
        assertThat(config("123456", "segredo", " ", false).mode()).isEqualTo(MetaConfig.Mode.UNAVAILABLE);
    }

    private static MetaConfig config(String appId, String appSecret, String key, boolean simulated) {
        return new MetaConfig(appId, appSecret, "config", "v21.0", "https://graph.facebook.com", key, simulated);
    }
}
