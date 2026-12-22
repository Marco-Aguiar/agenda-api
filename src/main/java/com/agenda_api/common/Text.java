package com.agenda_api.common;

import java.text.Normalizer;
import java.util.Locale;

public final class Text {

    private Text() {}

    /** Minúsculas, sem acentos e sem espaços nas pontas: "Horário " vira "horario". */
    public static String normalize(String text) {
        if (text == null) return "";
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).trim();
    }
}
