package com.agenda_api.common;

import java.util.regex.Pattern;

/** Mascara dado pessoal e segredo antes de ir para o log. */
public final class LogMask {

    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+");
    private static final Pattern JWT = Pattern.compile("eyJ[\\w-]+\\.[\\w-]+\\.[\\w-]+");
    private static final Pattern LONG_TOKEN = Pattern.compile("(?<![\\w-])[A-Za-z0-9_]{32,}(?![\\w-])");
    private static final Pattern PHONE = Pattern.compile("(?<![\\w-])\\+?\\d{8,}(?![\\w-])");

    private LogMask() {}

    /** +5511999990001 vira ***0001. */
    public static String phone(String phone) {
        if (phone == null) return null;
        return "***" + (phone.length() > 6 ? phone.substring(phone.length() - 4) : "");
    }

    /** maria@dominio.com vira m***@dominio.com. */
    public static String email(String email) {
        if (email == null) return null;
        int at = email.indexOf('@');
        return at < 1 ? "***" : email.charAt(0) + "***" + email.substring(at);
    }

    /** Para texto livre de terceiros (mensagem de exceção, resposta de API): tira e-mail, token e telefone. */
    public static String scrub(String text) {
        if (text == null) return null;
        String out = JWT.matcher(text).replaceAll("***");
        out = EMAIL.matcher(out).replaceAll("***");
        out = LONG_TOKEN.matcher(out).replaceAll("***");
        return PHONE.matcher(out).replaceAll("***");
    }
}
