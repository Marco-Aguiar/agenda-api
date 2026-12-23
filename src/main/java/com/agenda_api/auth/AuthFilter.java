package com.agenda_api.auth;

import com.agenda_api.common.tenant.TenantContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

/**
 * Lê o token Bearer, define o usuário e o estabelecimento da requisição e limpa tudo ao final.
 * Rotas públicas aceitam requisições sem token (e usam o token do cliente, se vier).
 */
@Component
class AuthFilter extends OncePerRequestFilter {

    private final JwtService jwt;

    AuthFilter(JwtService jwt) {
        this.jwt = jwt;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            String header = request.getHeader("Authorization");
            Optional<AuthPrincipal> principal = header != null && header.startsWith("Bearer ")
                    ? jwt.parse(header.substring(7).trim())
                    : Optional.empty();

            if (principal.isPresent()) {
                CurrentUser.set(principal.get());
                TenantContext.set(principal.get().tenantId());
            } else if (!isOpen(request)) {
                response.setStatus(401);
                response.setCharacterEncoding("UTF-8");
                response.setContentType("application/json");
                response.getWriter().write("{\"error\":\"Não autenticado\"}");
                return;
            }
            chain.doFilter(request, response);
        } finally {
            CurrentUser.clear();
            TenantContext.clear();
        }
    }

    private static boolean isOpen(HttpServletRequest request) {
        String path = request.getRequestURI();
        return "OPTIONS".equals(request.getMethod())
                || path.startsWith("/api/public/")
                || path.equals("/api/auth/signup")
                || path.equals("/api/auth/login")
                || path.startsWith("/api/bot/")
                || path.startsWith("/actuator/health")
                || path.equals("/error")
                || path.equals("/api/integrations/google/callback");
    }
}
