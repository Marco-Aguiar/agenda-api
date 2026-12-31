package com.agenda_api.finance;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class FinanceDtos {

    private FinanceDtos() {}

    /**
     * Corpo de "concluir com pagamento" e de "confirmar/corrigir pagamento". paidCents é BigDecimal só
     * para recusar valor com casas decimais em vez de truncá-lo; method é texto para a mensagem de
     * erro ser amigável.
     */
    public record PaymentRequest(BigDecimal paidCents, String paymentMethod) {}

    /** Uma versão do pagamento. current=false: foi substituída por uma correção em supersededAt. */
    public record PaymentView(UUID id, int paidCents, PaymentMethod paymentMethod, BigDecimal commissionPercent,
                              int professionalCents, int houseCents, UUID recordedBy, String recordedByName,
                              Instant recordedAt, Instant supersededAt, boolean current) {}

    public record ProfessionalTotals(UUID professionalId, String professionalName, long receivedCents,
                                     long professionalCents, long houseCents, long paidCount,
                                     long averageTicketCents) {}

    public record MethodTotals(PaymentMethod paymentMethod, long receivedCents, long paidCount) {}

    /** professionalId: filtro aplicado (para o profissional logado, sempre ele mesmo). */
    public record FinanceReport(LocalDate from, LocalDate to, UUID professionalId, long totalReceivedCents,
                                long totalProfessionalCents, long totalHouseCents, long paidCount,
                                long averageTicketCents, List<ProfessionalTotals> byProfessional,
                                List<MethodTotals> byMethod) {}

    /** Atendimento concluído sem pagamento. daysPending: períodos completos de 24h desde o início do atendimento. */
    public record PendingPayment(UUID appointmentId, Instant startAt, UUID customerId, String customerName,
                                 String customerPhone, UUID serviceId, String serviceName, UUID professionalId,
                                 String professionalName, int priceCents, long daysPending) {}

    /** totalCount e totalPriceCents cobrem todos os pendentes do filtro, não só a página. Não é receita. */
    public record PendingPayments(List<PendingPayment> items, int page, int size, long totalCount,
                                  long totalPriceCents) {}

    /** Média em centavos inteiros, arredondada para o centavo mais próximo. Sem atendimentos, 0. */
    public static long average(long totalCents, long count) {
        return count == 0 ? 0 : (totalCents + count / 2) / count;
    }
}
