package com.agenda_api.bot;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Dados da conversa do bot, guardados como linhas chave=valor (valores codificados em URL). */
public final class SessionData {

    private final Map<String, String> values = new LinkedHashMap<>();

    public static SessionData decode(String text) {
        SessionData data = new SessionData();
        if (text == null || text.isBlank()) return data;
        for (String line : text.split("\n")) {
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            data.values.put(line.substring(0, eq), URLDecoder.decode(line.substring(eq + 1), StandardCharsets.UTF_8));
        }
        return data;
    }

    public String encode() {
        StringBuilder sb = new StringBuilder();
        values.forEach((k, v) -> sb.append(k).append('=').append(URLEncoder.encode(v, StandardCharsets.UTF_8)).append('\n'));
        return sb.toString();
    }

    public String get(String key) {
        return values.get(key);
    }

    public void put(String key, String value) {
        values.put(key, value);
    }

    public void putList(String key, List<String> items, String separator) {
        values.put(key, String.join(separator, items));
    }

    public List<String> getList(String key, String separator) {
        String raw = values.get(key);
        if (raw == null || raw.isEmpty()) return List.of();
        return Arrays.asList(raw.split(java.util.regex.Pattern.quote(separator)));
    }

    public void clear() {
        values.clear();
    }

    public boolean has(String key) {
        return values.containsKey(key);
    }
}
