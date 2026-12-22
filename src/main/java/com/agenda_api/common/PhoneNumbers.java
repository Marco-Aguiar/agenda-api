package com.agenda_api.common;

/** Normaliza celulares para o formato E.164 (+5515999990000), assumindo Brasil quando não há código do país. */
public final class PhoneNumbers {

    private PhoneNumbers() {}

    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Celular é obrigatório");
        }
        String digits = raw.replaceAll("\\D", "");
        boolean international = raw.trim().startsWith("+");
        if (digits.startsWith("00")) {
            digits = digits.substring(2);
            international = true;
        }
        if (international) {
            if (digits.length() < 8 || digits.length() > 15 || digits.startsWith("0")) {
                throw new IllegalArgumentException("Celular inválido");
            }
            return "+" + digits;
        }
        if (digits.length() == 10 || digits.length() == 11) {
            return "+55" + digits;
        }
        if ((digits.length() == 12 || digits.length() == 13) && digits.startsWith("55")) {
            return "+" + digits;
        }
        throw new IllegalArgumentException("Celular inválido");
    }

    /** O WhatsApp trabalha com o número sem o "+". */
    public static String digitsOnly(String e164) {
        return e164.replace("+", "");
    }
}
