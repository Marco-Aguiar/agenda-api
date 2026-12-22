package com.agenda_api.appointment;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;

/** Geração e hash dos códigos de verificação. O código em texto puro nunca é guardado. */
public final class CodeHasher {

    private static final SecureRandom RANDOM = new SecureRandom();

    private CodeHasher() {}

    /** Seis dígitos, com zeros à esquerda. */
    public static String newCode() {
        return String.format("%06d", RANDOM.nextInt(1_000_000));
    }

    public static String hash(String code, String phone) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((code + ":" + phone).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static boolean matches(String code, String phone, String storedHash) {
        return MessageDigest.isEqual(hash(code, phone).getBytes(StandardCharsets.UTF_8),
                storedHash.getBytes(StandardCharsets.UTF_8));
    }
}
