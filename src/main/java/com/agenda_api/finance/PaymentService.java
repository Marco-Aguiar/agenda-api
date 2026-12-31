package com.agenda_api.finance;

import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.auth.UserAccount;
import com.agenda_api.auth.UserRepository;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.finance.FinanceDtos.PaymentRequest;
import com.agenda_api.finance.FinanceDtos.PaymentView;
import com.agenda_api.professional.ProfessionalRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Confirma e corrige o pagamento de um atendimento, sempre gravando o snapshot da comissão. */
@Service
public class PaymentService {

    private static final int MAX_PAID_CENTS = 10_000_000; // R$ 100.000,00: acima disso é erro de digitação

    private final PaymentRepository payments;
    private final ProfessionalRepository professionals;
    private final UserRepository users;
    private final Clock clock;

    public PaymentService(PaymentRepository payments, ProfessionalRepository professionals, UserRepository users,
                          Clock clock) {
        this.payments = payments;
        this.professionals = professionals;
        this.users = users;
        this.clock = clock;
    }

    /**
     * Primeiro pagamento: usa o percentual atual do profissional. Correção (já existe pagamento vigente):
     * só dono ou gerente, mantém o percentual do snapshot original e preserva a versão anterior.
     * Quem chama já conferiu que o agendamento é do usuário e está concluído.
     */
    @Transactional
    public Payment confirm(UUID appointmentId, UUID professionalId, UUID customerId, Instant serviceAt,
                           PaymentRequest request) {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        int paidCents = paidCents(request);
        PaymentMethod method = method(request);
        Instant now = clock.instant();

        Payment current = payments.findByAppointmentIdAndSupersededAtIsNull(appointmentId).orElse(null);
        BigDecimal percent;
        if (current != null) {
            if (me.role() == Role.PROFESSIONAL) {
                throw ApiException.forbidden("Só o dono ou o gerente pode corrigir um pagamento já confirmado");
            }
            percent = current.getCommissionPercent();
            current.supersede(now);
            payments.saveAndFlush(current); // libera o índice único de "pagamento vigente" antes do novo
        } else {
            percent = professionals.findById(professionalId)
                    .orElseThrow(() -> ApiException.notFound("Profissional não encontrado")).getCommissionPercent();
        }
        return payments.saveAndFlush(new Payment(TenantContext.require(), appointmentId, professionalId, customerId,
                serviceAt, paidCents, method, percent, me.subjectId(), now));
    }

    @Transactional(readOnly = true)
    public List<PaymentView> history(UUID appointmentId) {
        List<Payment> list = payments.findByAppointmentIdOrderByRecordedAtDesc(appointmentId);
        Map<UUID, String> names = users.findAllById(list.stream().map(Payment::getRecordedBy).distinct().toList())
                .stream().collect(Collectors.toMap(UserAccount::getId, UserAccount::getName));
        return list.stream().map(p -> new PaymentView(p.getId(), p.getPaidCents(), p.getMethod(),
                p.getCommissionPercent(), p.getProfessionalCents(), p.getHouseCents(), p.getRecordedBy(),
                names.get(p.getRecordedBy()), p.getRecordedAt(), p.getSupersededAt(),
                p.getSupersededAt() == null)).toList();
    }

    private static int paidCents(PaymentRequest r) {
        if (r == null || r.paidCents() == null) throw ApiException.badRequest("Informe o valor pago em centavos");
        BigDecimal value = r.paidCents();
        if (value.signum() < 0) throw ApiException.badRequest("O valor pago não pode ser negativo");
        if (value.stripTrailingZeros().scale() > 0) {
            throw ApiException.badRequest("O valor pago deve ser informado em centavos inteiros");
        }
        if (value.compareTo(BigDecimal.valueOf(MAX_PAID_CENTS)) > 0) {
            throw ApiException.badRequest("Valor pago acima do limite de R$ 100.000,00");
        }
        return value.intValueExact();
    }

    private static PaymentMethod method(PaymentRequest r) {
        String raw = r.paymentMethod() == null ? "" : r.paymentMethod().trim().toUpperCase();
        return Arrays.stream(PaymentMethod.values()).filter(m -> m.name().equals(raw)).findFirst()
                .orElseThrow(() -> ApiException.badRequest(
                        "Forma de pagamento inválida. Use CASH, PIX, CREDIT_CARD, DEBIT_CARD ou OTHER"));
    }
}
