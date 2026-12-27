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
    private final UserRepository users;

    AuthFilter(JwtService jwt, UserRepository users) {
        this.jwt = jwt;
        this.users = users;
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
                AuthPrincipal auth = principal.get();
                TenantContext.set(auth.tenantId());
                if (!isStillAuthorized(auth)) {
                    response.setStatus(401);
                    response.setCharacterEncoding("UTF-8");
                    response.setContentType("application/json");
                    response.getWriter().write("{\"error\":\"Acesso revogado\"}");
                    return;
                }
                CurrentUser.set(auth);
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

    /**
     * Token de equipe não basta ser válido: o usuário precisa continuar ativo,
     * no mesmo estabelecimento e com o mesmo papel. Assim, desativar um
     * profissional ou gerente revoga o acesso imediatamente, sem esperar o
     * token expirar. Token de cliente não tem linha em users e segue o fluxo público.
     */
    private boolean isStillAuthorized(AuthPrincipal auth) {
        if (auth.role() == Role.CUSTOMER) return true;
        return users.findById(auth.subjectId())
                .filter(UserAccount::isActive)
                .filter(user -> user.getTenantId().equals(auth.tenantId()))
                .filter(user -> user.getRole() == auth.role())
                .isPresent();
    }

    private static boolean isOpen(HttpServletRequest request) {
        String path = request.getRequestURI();
        return "OPTIONS".equals(request.getMethod())
                || path.startsWith("/api/public/")
                || path.equals("/api/auth/signup")
                || path.equals("/api/auth/login")
                || ("POST".equals(request.getMethod())
                && (path.equals("/api/auth/forgot-password")
                || path.equals("/api/auth/reset-password")))
                || path.startsWith("/api/bot/")
                || path.startsWith("/actuator/health")
                || path.equals("/error")
                || path.equals("/api/integrations/google/callback");
    }
}
