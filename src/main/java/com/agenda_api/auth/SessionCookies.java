package com.agenda_api.auth;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Cookies de sessão: um da equipe e um do cliente por estabelecimento (o slug vai no nome).
 * Sempre HttpOnly, SameSite=Lax e Path=/api; Secure conforme agenda.session.cookie-secure (obrigatório em prod).
 */
@Component
public class SessionCookies {

    public static final Duration CUSTOMER_TTL = Duration.ofHours(2);
    static final String STAFF = "agenda_session";
    static final String CUSTOMER_PREFIX = "agenda_customer_";
    private static final String PUBLIC_PREFIX = "/api/public/";

    private final boolean secure;

    public SessionCookies(@Value("${agenda.session.cookie-secure:false}") boolean secure) {
        this.secure = secure;
    }

    public void setStaff(HttpServletResponse response, String token) {
        response.addHeader("Set-Cookie", header(STAFF, token, AuthService.STAFF_TOKEN_TTL));
    }

    public void clearStaff(HttpServletResponse response) {
        response.addHeader("Set-Cookie", header(STAFF, "", Duration.ZERO));
    }

    public void setCustomer(HttpServletResponse response, String slug, String token) {
        response.addHeader("Set-Cookie", header(CUSTOMER_PREFIX + slug, token, CUSTOMER_TTL));
    }

    public void clearCustomer(HttpServletResponse response, String slug) {
        response.addHeader("Set-Cookie", header(CUSTOMER_PREFIX + slug, "", Duration.ZERO));
    }

    String header(String name, String value, Duration maxAge) {
        return ResponseCookie.from(name, value).httpOnly(true).secure(secure).sameSite("Lax").path("/api")
                .maxAge(maxAge).build().toString();
    }

    static String bearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        return header != null && header.startsWith("Bearer ") ? header.substring(7).trim() : null;
    }

    /** Em /api/public/{slug}/... vale só o cookie do cliente daquele slug; no resto, só o da equipe. */
    static String cookie(HttpServletRequest request) {
        String path = request.getRequestURI();
        String name = STAFF;
        if (path.startsWith(PUBLIC_PREFIX)) {
            String rest = path.substring(PUBLIC_PREFIX.length());
            int slash = rest.indexOf('/');
            name = CUSTOMER_PREFIX + (slash < 0 ? rest : rest.substring(0, slash));
        }
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie c : cookies) {
            if (c.getName().equals(name) && !c.getValue().isBlank()) return c.getValue();
        }
        return null;
    }

    /** Token desta requisição, para o logout revogar: Bearer se veio, senão o cookie da rota. */
    public static String token(HttpServletRequest request) {
        String bearer = bearer(request);
        return bearer != null ? bearer : cookie(request);
    }
}
