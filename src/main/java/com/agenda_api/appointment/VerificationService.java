package com.agenda_api.appointment;

import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class VerificationService {

    public static final String BOOKING = "BOOKING";
    public static final String ACCESS = "ACCESS";

    private static final Duration CODE_TTL = Duration.ofMinutes(10);
    private static final int MAX_ATTEMPTS = 5;
    private static final int MAX_CODES_PER_WINDOW = 3;

    private final VerificationCodeRepository codes;
    private final Clock clock;

    public VerificationService(VerificationCodeRepository codes, Clock clock) {
        this.codes = codes;
        this.clock = clock;
    }

    /** Gera e guarda um código novo. Devolve o código em texto puro, para enviar ao cliente. */
    @Transactional
    public String issue(String phone, UUID appointmentId, String purpose) {
        Instant now = clock.instant();
        if (codes.countByPhoneAndPurposeAndCreatedAtAfter(phone, purpose, now.minus(CODE_TTL)) >= MAX_CODES_PER_WINDOW) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Muitos códigos solicitados. Tente novamente em alguns minutos");
        }
        String code = CodeHasher.newCode();
        codes.save(new VerificationCode(TenantContext.require(), phone, CodeHasher.hash(code, phone),
                now.plus(CODE_TTL), appointmentId, purpose));
        return code;
    }

    /**
     * Invalida todos os códigos não consumidos do agendamento e gera um novo.
     * Usado pelo resend-code para garantir que o código anterior não funcione mais.
     */
    @Transactional
    public String reissue(String phone, UUID appointmentId) {
        Instant now = clock.instant();
        if (codes.countByPhoneAndPurposeAndCreatedAtAfter(phone, BOOKING, now.minus(CODE_TTL)) >= MAX_CODES_PER_WINDOW) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Muitos códigos solicitados. Tente novamente em alguns minutos");
        }
        codes.consumeAllByAppointmentId(appointmentId, now);
        codes.flush();
        String code = CodeHasher.newCode();
        codes.save(new VerificationCode(TenantContext.require(), phone, CodeHasher.hash(code, phone),
                now.plus(CODE_TTL), appointmentId, BOOKING));
        return code;
    }

    /**
     * Confere o código. Tentativas erradas ficam registradas mesmo quando a exceção é lançada
     * (noRollbackFor), para limitar força bruta.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public void verify(String phone, UUID appointmentId, String purpose, String code) {
        Instant now = clock.instant();
        VerificationCode stored = (appointmentId != null
                ? codes.findFirstByAppointmentIdAndConsumedAtIsNullOrderByCreatedAtDesc(appointmentId)
                : codes.findFirstByPhoneAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(phone, purpose))
                .orElseThrow(() -> ApiException.badRequest("Código inválido ou expirado"));
        if (stored.getExpiresAt().isBefore(now)) throw ApiException.badRequest("Código inválido ou expirado");
        if (stored.getAttempts() >= MAX_ATTEMPTS) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Muitas tentativas. Solicite um novo código");
        }
        stored.registerAttempt();
        codes.saveAndFlush(stored);
        if (code == null || !CodeHasher.matches(code.trim(), phone, stored.getCodeHash())) {
            throw ApiException.badRequest("Código inválido ou expirado");
        }
        stored.consume(now);
        codes.saveAndFlush(stored);
    }
}
