package com.agenda_api.auth;

import com.agenda_api.auth.AuthDtos.AuthResponse;
import com.agenda_api.auth.AuthDtos.CreateManagerRequest;
import com.agenda_api.auth.AuthDtos.LoginRequest;
import com.agenda_api.auth.AuthDtos.ManagerView;
import com.agenda_api.auth.AuthDtos.MeResponse;
import com.agenda_api.auth.AuthDtos.SignupRequest;
import com.agenda_api.auth.AuthDtos.SwitchTenantRequest;
import com.agenda_api.auth.AuthDtos.TenantRef;
import com.agenda_api.auth.AuthDtos.TokenResponse;
import com.agenda_api.common.PhoneNumbers;
import com.agenda_api.common.Slugs;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.common.tenant.TenantLookup;
import com.agenda_api.legal.LegalService;
import com.agenda_api.notification.EmailSender;
import com.agenda_api.notification.MessageTemplates;
import com.agenda_api.notification.ReminderRule;
import com.agenda_api.common.PhoneNumbers;
import com.agenda_api.notification.ReminderRuleRepository;
import com.agenda_api.professional.ProfessionalRepository;
import com.agenda_api.tenant.Tenant;
import com.agenda_api.tenant.TenantRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class AuthService {

    static final Duration STAFF_TOKEN_TTL = Duration.ofHours(12);
    private static final Duration RESET_TOKEN_TTL = Duration.ofHours(1);
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final TenantRepository tenants;
    private final UserRepository users;
    private final ReminderRuleRepository reminderRules;
    private final ProfessionalRepository professionals;
    private final PasswordResetTokenRepository resetTokens;
    private final TenantLookup lookup;
    private final JwtService jwt;
    private final EmailSender emailSender;
    private final Clock clock;
    private final LegalService legal;

    @Value("${agenda.frontend-url:http://localhost:5173}")
    private String frontendUrl;

    public AuthService(TenantRepository tenants, UserRepository users, ReminderRuleRepository reminderRules,
                       ProfessionalRepository professionals, PasswordResetTokenRepository resetTokens,
                       TenantLookup lookup, JwtService jwt, EmailSender emailSender, Clock clock,
                       LegalService legal) {
        this.legal = legal;
        this.tenants = tenants;
        this.users = users;
        this.reminderRules = reminderRules;
        this.professionals = professionals;
        this.resetTokens = resetTokens;
        this.lookup = lookup;
        this.jwt = jwt;
        this.emailSender = emailSender;
        this.clock = clock;
    }

    /** O chamador já definiu o TenantContext com tenantId antes de abrir a transação. */
    @Transactional
    public AuthResponse signup(UUID tenantId, SignupRequest r) {
        String businessName = required(r.businessName(), "Nome do estabelecimento");
        String ownerName = required(r.ownerName(), "Seu nome");
        String email = required(r.email(), "E-mail").toLowerCase();
        if (!EMAIL.matcher(email).matches()) throw ApiException.badRequest("E-mail inválido");
        if (r.password() == null || r.password().length() < 8) {
            throw ApiException.badRequest("A senha precisa ter pelo menos 8 caracteres");
        }
        String slug = Slugs.slugify(r.slug() == null || r.slug().isBlank() ? businessName : r.slug());
        if (slug.length() < 3) throw ApiException.badRequest("Endereço (slug) precisa ter pelo menos 3 caracteres");
        String phone = r.phone() == null || r.phone().isBlank() ? null : PhoneNumbers.normalize(r.phone());

        tenants.save(new Tenant(tenantId, slug, businessName));
        UserAccount owner = users.save(new UserAccount(tenantId, Role.OWNER, ownerName, email, phone,
                PasswordHasher.hash(r.password())));
        reminderRules.save(new ReminderRule(tenantId, 24 * 60, com.agenda_api.notification.NotificationChannel.WHATSAPP));
        reminderRules.save(new ReminderRule(tenantId, 2 * 60, com.agenda_api.notification.NotificationChannel.WHATSAPP));
        users.flush();
        legal.acceptAtSignup(owner.getId(), r.acceptedTermsVersion(), r.acceptedPrivacyVersion());

        String token = jwt.issue(new AuthPrincipal(owner.getId(), tenantId, Role.OWNER), STAFF_TOKEN_TTL);
        return new AuthResponse(token, owner.getId(), tenantId, Role.OWNER, ownerName);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest r) {
        if (r.email() == null || r.password() == null) throw ApiException.badRequest("Informe e-mail e senha");
        var row = lookup.findLogin(r.email().trim().toLowerCase())
                .filter(l -> PasswordHasher.verify(r.password(), l.passwordHash()))
                .orElseThrow(() -> ApiException.unauthorized("E-mail ou senha inválidos"));
        Role role = Role.valueOf(row.role());
        String token = jwt.issue(new AuthPrincipal(row.userId(), row.tenantId(), role), STAFF_TOKEN_TTL);
        return new AuthResponse(token, row.userId(), row.tenantId(), role, row.name());
    }

    @Transactional(readOnly = true)
    public MeResponse me() {
        AuthPrincipal p = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        UserAccount user = users.findById(p.subjectId()).orElseThrow(() -> ApiException.unauthorized("Usuário não encontrado"));
        UUID professionalId = professionals.findByUserId(user.getId()).map(pr -> pr.getId()).orElse(null);
        Tenant tenant = tenants.findById(user.getTenantId()).orElseThrow(() -> ApiException.unauthorized("Estabelecimento não encontrado"));
        List<TenantRef> tenantRefs = List.of(new TenantRef(tenant.getId(), tenant.getSlug(), tenant.getName(), tenant.getLogoUrl(), user.getRole()));
        return new MeResponse(user.getId(), user.getTenantId(), user.getRole(), user.getName(), user.getEmail(), professionalId, tenantRefs);
    }

    @Transactional(readOnly = true)
    public TokenResponse switchTenant(SwitchTenantRequest r) {
        AuthPrincipal p = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        UserAccount user = users.findById(p.subjectId()).orElseThrow(() -> ApiException.unauthorized("Usuário não encontrado"));
        if (!user.getTenantId().equals(r.tenantId())) throw ApiException.forbidden("Sem acesso a este estabelecimento");
        String token = jwt.issue(new AuthPrincipal(user.getId(), user.getTenantId(), user.getRole()), STAFF_TOKEN_TTL);
        return new TokenResponse(token);
    }

    @Transactional
    public ManagerView createManager(CreateManagerRequest r) {
        CurrentUser.requireRole(Role.OWNER);
        if (r.name() == null || r.name().isBlank()) throw ApiException.badRequest("Nome é obrigatório");
        String email = r.email() == null ? "" : r.email().trim().toLowerCase();
        if (!EMAIL.matcher(email).matches()) throw ApiException.badRequest("E-mail inválido");
        if (r.password() == null || r.password().length() < 8)
            throw ApiException.badRequest("A senha precisa ter pelo menos 8 caracteres");
        String phone = r.phone() == null || r.phone().isBlank() ? null : PhoneNumbers.normalize(r.phone());
        UUID tenantId = TenantContext.require();
        try {
            UserAccount user = users.saveAndFlush(new UserAccount(tenantId, Role.MANAGER, r.name().trim(),
                    email, phone, PasswordHasher.hash(r.password())));
            return managerView(user);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("Este e-mail já está cadastrado");
        }
    }

    @Transactional(readOnly = true)
    public List<ManagerView> managers() {
        CurrentUser.requireRole(Role.OWNER);
        return users.findByRoleOrderByNameAsc(Role.MANAGER).stream().map(this::managerView).toList();
    }

    @Transactional
    public ManagerView updateManagerActive(UUID id, Boolean active) {
        CurrentUser.requireRole(Role.OWNER);
        if (active == null) throw ApiException.badRequest("Informe se o gerente deve ficar ativo");
        UserAccount user = users.findById(id)
                .filter(u -> u.getRole() == Role.MANAGER)
                .orElseThrow(() -> ApiException.notFound("Gerente não encontrado"));
        user.setActive(active);
        return managerView(users.saveAndFlush(user));
    }

    private ManagerView managerView(UserAccount user) {
        return new ManagerView(user.getId(), user.getTenantId(), user.getRole(), user.getName(),
                user.getEmail(), user.isActive());
    }

    /**
     * Gera token de redefinição de senha e envia por e-mail.
     * Sempre retorna 204 — não revela se o e-mail existe.
     */
    public void forgotPassword(String email) {
        if (email == null || email.isBlank()) return;
        lookup.findLogin(email.trim().toLowerCase()).ifPresent(row -> {
            TenantContext.set(row.tenantId());
            String rawToken = UUID.randomUUID().toString();
            resetTokens.save(new PasswordResetToken(row.tenantId(), row.userId(),
                    hashToken(rawToken), clock.instant().plus(RESET_TOKEN_TTL)));
            String link = frontendUrl + "/painel/resetar-senha?token=" + rawToken;
            emailSender.send(email.trim(), MessageTemplates.passwordResetSubject(),
                    MessageTemplates.passwordResetEmail(link));
        });
    }

    /**
     * Valida o token e atualiza a senha.
     * TenantContext é definido aqui (após lookup SECURITY DEFINER) antes de qualquer operação JPA.
     */
    public void resetPassword(String rawToken, String newPassword) {
        if (rawToken == null || rawToken.isBlank()) throw ApiException.badRequest("Token inválido ou expirado");
        if (newPassword == null || newPassword.length() < 8)
            throw ApiException.badRequest("A senha precisa ter pelo menos 8 caracteres");
        String hash = hashToken(rawToken.trim());
        TenantLookup.ResetTokenRow row = lookup.findResetToken(hash)
                .orElseThrow(() -> ApiException.badRequest("Token inválido ou expirado"));
        if (row.usedAt() != null || row.expiresAt().isBefore(clock.instant()))
            throw ApiException.badRequest("Token inválido ou expirado");
        TenantContext.set(row.tenantId());
        UserAccount user = users.findById(row.userId())
                .orElseThrow(() -> ApiException.badRequest("Token inválido ou expirado"));
        user.setPasswordHash(PasswordHasher.hash(newPassword));
        users.save(user);
        resetTokens.findByTokenHash(hash).ifPresent(t -> {
            t.markUsed(clock.instant());
            resetTokens.save(t);
        });
    }

    static String hashToken(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String required(String value, String label) {
        if (value == null || value.isBlank()) throw ApiException.badRequest(label + " é obrigatório");
        return value.trim();
    }
}
