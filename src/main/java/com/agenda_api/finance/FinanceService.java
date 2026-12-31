package com.agenda_api.finance;

import com.agenda_api.common.error.ApiException;
import com.agenda_api.finance.FinanceDtos.FinanceReport;
import com.agenda_api.finance.FinanceDtos.MethodTotals;
import com.agenda_api.finance.FinanceDtos.ProfessionalTotals;
import com.agenda_api.professional.Professional;
import com.agenda_api.professional.ProfessionalRepository;
import com.agenda_api.professional.ProfessionalService;
import com.agenda_api.tenant.TenantService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Receita realizada: só pagamentos confirmados e vigentes, pela data do atendimento. */
@Service
public class FinanceService {

    private final PaymentRepository payments;
    private final ProfessionalRepository professionals;
    private final ProfessionalService professionalService;
    private final TenantService tenants;

    public FinanceService(PaymentRepository payments, ProfessionalRepository professionals,
                          ProfessionalService professionalService, TenantService tenants) {
        this.payments = payments;
        this.professionals = professionals;
        this.professionalService = professionalService;
        this.tenants = tenants;
    }

    /** Datas no fuso do estabelecimento, inclusive. Dono e gerente veem todos; o profissional, só os próprios números. */
    @Transactional(readOnly = true)
    public FinanceReport report(LocalDate from, LocalDate to, UUID professionalFilter) {
        UUID own = professionalService.currentProfessionalId(); // também exige usuário da equipe
        if (own != null && professionalFilter != null && !own.equals(professionalFilter)) {
            throw ApiException.forbidden("Você só pode ver o seu próprio financeiro");
        }
        if (to.isBefore(from) || to.isAfter(from.plusDays(366))) {
            throw ApiException.badRequest("Período inválido (máximo de 366 dias)");
        }
        UUID target = own != null ? own : professionalFilter;
        ZoneId zone = ZoneId.of(tenants.current().getTimezone());
        Instant start = from.atStartOfDay(zone).toInstant();
        Instant end = to.plusDays(1).atStartOfDay(zone).toInstant();

        List<Object[]> rows = payments.totalsByProfessional(start, end, target);
        Map<UUID, String> names = professionals.findAllById(rows.stream().map(r -> (UUID) r[0]).toList()).stream()
                .collect(Collectors.toMap(Professional::getId, Professional::getDisplayName));
        List<ProfessionalTotals> byProfessional = rows.stream()
                .map(r -> new ProfessionalTotals((UUID) r[0], names.get((UUID) r[0]), n(r[1]), n(r[2]), n(r[3]),
                        n(r[4]), FinanceDtos.average(n(r[1]), n(r[4]))))
                .sorted(Comparator.comparing(ProfessionalTotals::professionalName)).toList();
        List<MethodTotals> byMethod = payments.totalsByMethod(start, end, target).stream()
                .map(r -> new MethodTotals((PaymentMethod) r[0], n(r[1]), n(r[2])))
                .sorted(Comparator.comparing(MethodTotals::paymentMethod)).toList();

        long received = byProfessional.stream().mapToLong(ProfessionalTotals::receivedCents).sum();
        long count = byProfessional.stream().mapToLong(ProfessionalTotals::paidCount).sum();
        return new FinanceReport(from, to, target, received,
                byProfessional.stream().mapToLong(ProfessionalTotals::professionalCents).sum(),
                byProfessional.stream().mapToLong(ProfessionalTotals::houseCents).sum(),
                count, FinanceDtos.average(received, count), byProfessional, byMethod);
    }

    private static long n(Object value) {
        return ((Number) value).longValue();
    }
}
