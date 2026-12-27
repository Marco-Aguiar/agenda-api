package com.agenda_api.common.ratelimit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Limite por IP nas rotas públicas que custam dinheiro ou aceitam força bruta:
 * login, cadastro, recuperação de senha, reserva e códigos do WhatsApp.
 * Atrás de proxy confiável, habilite agenda.rate-limit.trust-forwarded-for.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RateLimitFilter extends OncePerRequestFilter {

    private record Rule(Pattern path, int limit, Duration window, String name) {}

    private static final List<Rule> RULES = List.of(
            new Rule(Pattern.compile("^/api/auth/login$"), 10, Duration.ofMinutes(10), "login"),
            new Rule(Pattern.compile("^/api/auth/signup$"), 5, Duration.ofHours(1), "signup"),
            new Rule(Pattern.compile("^/api/auth/forgot-password$"), 5, Duration.ofHours(1), "forgot-password"),
            new Rule(Pattern.compile("^/api/public/[^/]+/appointments$"), 20, Duration.ofMinutes(10), "hold"),
            new Rule(Pattern.compile("^/api/public/[^/]+/appointments/[^/]+/confirm$"), 20, Duration.ofMinutes(10), "confirm"),
            new Rule(Pattern.compile("^/api/public/[^/]+/appointments/[^/]+/resend-code$"), 10, Duration.ofMinutes(10), "resend-code"),
            new Rule(Pattern.compile("^/api/public/[^/]+/me/code$"), 10, Duration.ofMinutes(10), "access-code"),
            new Rule(Pattern.compile("^/api/public/[^/]+/me/token$"), 20, Duration.ofMinutes(10), "access-token")
    );

    private final RateLimiter limiter;
    private final boolean trustForwardedFor;

    public RateLimitFilter(RateLimiter limiter,
                           @Value("${agenda.rate-limit.trust-forwarded-for:false}") boolean trustForwardedFor) {
        this.limiter = limiter;
        this.trustForwardedFor = trustForwardedFor;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Rule rule = "POST".equals(request.getMethod()) ? ruleFor(request.getRequestURI()) : null;
        if (rule != null && !limiter.tryAcquire(rule.name() + ":" + clientIp(request), rule.limit(), rule.window())) {
            response.setStatus(429);
            response.setHeader("Retry-After", String.valueOf(rule.window().toSeconds()));
            response.setCharacterEncoding("UTF-8");
            response.setContentType("application/json");
            response.getWriter().write("{\"error\":\"Muitas tentativas. Tente novamente em alguns minutos\"}");
            return;
        }
        chain.doFilter(request, response);
    }

    private static Rule ruleFor(String path) {
        return RULES.stream().filter(rule -> rule.path().matcher(path).matches()).findFirst().orElse(null);
    }

    private String clientIp(HttpServletRequest request) {
        if (trustForwardedFor) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
