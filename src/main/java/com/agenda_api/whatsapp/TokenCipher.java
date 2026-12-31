package com.agenda_api.whatsapp;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/** AES-256-GCM para o que fica em repouso (token e PIN). A chave é o SHA-256 do segredo do ambiente. */
final class TokenCipher {

    private static final int IV_BYTES = 12;
    private static final SecureRandom RANDOM = new SecureRandom();

    private TokenCipher() {}

    /** Devolve base64(iv + texto cifrado com tag). */
    static String encrypt(String secret, String plain) {
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, secret, iv).doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = Arrays.copyOf(iv, IV_BYTES + encrypted.length);
            System.arraycopy(encrypted, 0, out, IV_BYTES, encrypted.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Falha ao cifrar credencial", e);
        }
    }

    static String decrypt(String secret, String encoded) {
        try {
            byte[] in = Base64.getDecoder().decode(encoded);
            byte[] plain = cipher(Cipher.DECRYPT_MODE, secret, Arrays.copyOf(in, IV_BYTES))
                    .doFinal(in, IV_BYTES, in.length - IV_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            // Chave trocada ou dado adulterado. A causa não segue adiante: não há nada útil nela.
            throw new IllegalStateException("Credencial guardada ilegível com a chave atual");
        }
    }

    private static Cipher cipher(int mode, String secret, byte[] iv) throws GeneralSecurityException {
        if (secret == null || secret.isBlank()) throw new GeneralSecurityException("chave ausente");
        byte[] key = MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8));
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        return cipher;
    }
}
