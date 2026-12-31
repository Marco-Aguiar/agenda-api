package com.agenda_api.reactivation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ReactivationDtos {

    private ReactivationDtos() {}

    public record TopService(UUID serviceId, String serviceName) {}

    /**
     * neverVisited=true: nunca teve visita concluída (lastVisitAt e daysSinceLastVisit nulos; use customerSince).
     * lastVisitAt é a última visita no estabelecimento; para o profissional logado, completedVisits,
     * totalSpentCents e topService contam só os atendimentos dele.
     * marketingConsent=false: o cliente não autorizou contato de reativação; ele aparece para a equipe saber
     * que falta o consentimento, mas eligible=false e marcar contato devolve 409.
     */
    public record InactiveCustomer(UUID customerId, String name, String phone, boolean neverVisited,
                                   Instant lastVisitAt, Long daysSinceLastVisit, Instant customerSince,
                                   long completedVisits, long totalSpentCents, TopService topService,
                                   Instant lastContactedAt, String lastContactedByName,
                                   boolean marketingConsent, boolean eligible) {}

    public record ContactRequest(String note) {}

    public record ContactView(UUID id, Instant contactedAt, UUID contactedBy, String contactedByName, String note) {}

    public record OptOutRequest(Boolean optOut) {}

    public record ReactivationStatus(UUID customerId, boolean optOut, Instant optOutAt, String optOutByName,
                                     Instant lastContactAt, List<ContactView> contacts) {}
}
