package com.agenda_api.auth;

import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.legal.LegalService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import org.springframework.beans.factory.annotation.Value;

import java.io.IOException;
import java.net.URI;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * Lê o token (Bearer ou, na falta dele, o cookie de sessão), define o usuário e o estabelecimento
 * da requisição e limpa tudo ao final.
 * Rotas públicas aceitam requisições sem token (e usam o token do cliente, se vier).
 * Sessão por cookie só altera dados se a requisição vier de uma origem nossa (proteção CSRF).
 */
@Component
class AuthFilter extends OncePerRequestFilter {

    private final JwtService jwt;
    private final UserRepository users;
    private final RevokedSessions revoked;
    private final LegalService legal;
    private final Set<String> trustedOrigins = new HashSet<>();

    AuthFilter(JwtService jwt, UserRepository users, RevokedSessions revoked, LegalService legal,
               @Value("${agenda.cors.allowed-origins:http://localhost:5173,http://localhost:3000}") String origins,
               @Value("${agenda.frontend-url:http://localhost:5173}") String frontendUrl) {
        this.jwt = jwt;
        this.users = users;
        this.revoked = revoked;
        this.legal = legal;
        for (String url : (origins + "," + frontendUrl).split(",")) {
            String origin = origin(url.trim());
            if (origin != null) trustedOrigins.add(origin);
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            String token = SessionCookies.bearer(request);
            boolean viaCookie = false;
            // Rotas que abrem sessão (login, cadastro...) ignoram cookie antigo; as públicas leem o do cliente.
            if (token == null && (!isOpen(request) || request.getRequestURI().startsWith("/api/public/"))) {
                token = SessionCookies.cookie(request);
                viaCookie = token != null;
            }
            Optional<AuthPrincipal> principal = token == null ? Optional.empty() : jwt.parse(token);
            if (principal.isPresent() && revoked.isRevoked(token)) principal = Optional.empty();

            if (principal.isPresent() && viaCookie && changesData(request) && !fromTrustedOrigin(request)) {
                response.setStatus(403);
                response.setCharacterEncoding("UTF-8");
                response.setContentType("application/json");
                response.getWriter().write("{\"error\":\"Origem não permitida\"}");
                return;
            }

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
                // Versão nova dos termos: o dono só segue no painel depois de aceitar. Link público, sessão
                // (/api/auth) e o próprio aceite (/api/legal) continuam liberados.
                if (auth.role() == Role.OWNER && !isOpen(request) && !request.getRequestURI().startsWith("/api/auth/")
                        && !request.getRequestURI().startsWith("/api/legal/")
                        && legal.ownerMustAccept(auth.subjectId())) {
                    response.setStatus(428);
                    response.setCharacterEncoding("UTF-8");
                    response.setContentType("application/json");
                    response.getWriter().write("{\"error\":\"Aceite os termos de uso e a política de privacidade para continuar\"}");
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

    private static boolean changesData(HttpServletRequest request) {
        String method = request.getMethod();
        return !"GET".equals(method) && !"HEAD".equals(method) && !"OPTIONS".equals(method);
    }

    /** O navegador sempre manda Origin (ou ao menos Referer) em POST/PUT/PATCH/DELETE; sem nenhum dos dois, recusa. */
    private boolean fromTrustedOrigin(HttpServletRequest request) {
        String source = request.getHeader("Origin");
        if (source == null) source = request.getHeader("Referer");
        return source != null && trustedOrigins.contains(origin(source));
    }

    private static String origin(String url) {
        try {
            URI uri = URI.create(url);
            if (uri.getScheme() == null || uri.getAuthority() == null) return null;
            return (uri.getScheme() + "://" + uri.getAuthority()).toLowerCase();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean isOpen(HttpServletRequest request) {
        String path = request.getRequestURI();
        return "OPTIONS".equals(request.getMethod())
                || path.startsWith("/api/public/")
                || path.equals("/api/legal")
                || path.equals("/api/auth/signup")
                || path.equals("/api/auth/login")
                || ("POST".equals(request.getMethod())
                && (path.equals("/api/auth/logout")
                || path.equals("/api/auth/forgot-password")
                || path.equals("/api/auth/reset-password")))
                || path.startsWith("/api/bot/")
                || path.startsWith("/actuator/health")
                || path.equals("/error")
                || path.equals("/api/integrations/google/callback");
    }
}
