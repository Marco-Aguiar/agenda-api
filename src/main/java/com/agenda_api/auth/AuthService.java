package com.agenda_api.auth;

import com.agenda_api.auth.AuthDtos.AuthResponse;
import com.agenda_api.auth.AuthDtos.LoginRequest;
import com.agenda_api.auth.AuthDtos.MeResponse;
import com.agenda_api.auth.AuthDtos.SignupRequest;
import com.agenda_api.common.PhoneNumbers;
import com.agenda_api.common.Slugs;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantLookup;
import com.agenda_api.notification.ReminderRule;
import com.agenda_api.notification.ReminderRuleRepository;
import com.agenda_api.professional.ProfessionalRepository;
import com.agenda_api.tenant.Tenant;
import com.agenda_api.tenant.TenantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class AuthService {

    static final Duration STAFF_TOKEN_TTL = Duration.ofHours(12);
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final TenantRepository tenants;
    private final UserRepository users;
    private final ReminderRuleRepository reminderRules;
    private final ProfessionalRepository professionals;
    private final TenantLookup lookup;
    private final JwtService jwt;

    public AuthService(TenantRepository tenants, UserRepository users, ReminderRuleRepository reminderRules,
                       ProfessionalRepository professionals, TenantLookup lookup, JwtService jwt) {
        this.tenants = tenants;
        this.users = users;
        this.reminderRules = reminderRules;
        this.professionals = professionals;
        this.lookup = lookup;
        this.jwt = jwt;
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
        reminderRules.save(new ReminderRule(tenantId, 24 * 60));
        reminderRules.save(new ReminderRule(tenantId, 2 * 60));
        users.flush();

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
        return new AuthResponse(token, row.userId(), row.tenantId(), role, null);
    }

    @Transactional(readOnly = true)
    public MeResponse me() {
        AuthPrincipal p = CurrentUser.requireRole(Role.OWNER, Role.PROFESSIONAL);
        UserAccount user = users.findById(p.subjectId()).orElseThrow(() -> ApiException.unauthorized("Usuário não encontrado"));
        UUID professionalId = professionals.findByUserId(user.getId()).map(pr -> pr.getId()).orElse(null);
        return new MeResponse(user.getId(), user.getTenantId(), user.getRole(), user.getName(), user.getEmail(), professionalId);
    }

    private static String required(String value, String label) {
        if (value == null || value.isBlank()) throw ApiException.badRequest(label + " é obrigatório");
        return value.trim();
    }
}
