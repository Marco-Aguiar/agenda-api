package com.agenda_api.customer;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Ficha do cliente. completedVisits = atendimentos concluídos; paidVisits = os que têm pagamento
 * confirmado (a diferença é pendingConfirmationVisits). totalSpentCents e averageTicketCents contam
 * só pagamento confirmado. Para o profissional logado, tudo se refere só aos atendimentos dele.
 */
public record CustomerSummary(UUID customerId, long completedVisits, long paidVisits, long pendingConfirmationVisits,
                              long noShows, Instant lastVisitAt, long totalSpentCents, long averageTicketCents,
                              List<TopService> topServices) {

    public record TopService(UUID serviceId, String serviceName, long count) {}
}
