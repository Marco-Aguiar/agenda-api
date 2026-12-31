package com.agenda_api.appointment;

import jakarta.validation.constraints.Size;
import com.agenda_api.finance.PaymentMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class AppointmentDtos {

    private AppointmentDtos() {}

    /** Só existe para agendamento COMPLETED: PENDING = falta confirmar se veio e quanto pagou. */
    public enum PaymentStatus { PENDING, PAID }

    /**
     * Visão do painel (dono e profissional). paymentStatus é null fora de COMPLETED;
     * paidCents e paymentMethod só vêm quando paymentStatus = PAID. viaRotation: o cliente não escolheu
     * profissional e quem atende foi definido pelo rodízio.
     */
    public record AppointmentView(UUID id, AppointmentStatus status, Instant startAt, Instant endAt,
                                  UUID professionalId, String professionalName, UUID customerId, String customerName,
                                  String customerPhone, UUID serviceId, String serviceName, int priceCents,
                                  boolean countsAsAbsence, AppointmentSource source, PaymentStatus paymentStatus,
                                  Integer paidCents, PaymentMethod paymentMethod, boolean viaRotation) {}

    /**
     * Corpo opcional de /complete. attended=false registra falta (sem pagamento). Com paidCents e
     * paymentMethod, conclui e confirma o pagamento. Sem eles, conclui com pagamento pendente.
     */
    public record CompleteRequest(Boolean attended, BigDecimal paidCents, String paymentMethod) {}

    /** Visão do cliente (link público e bot). */
    public record PublicAppointmentView(UUID id, AppointmentStatus status, Instant startAt, Instant endAt,
                                        UUID professionalId, String professionalName, UUID serviceId,
                                        String serviceName, int priceCents) {}

    public record CancelResult(boolean countedAsAbsence) {}

    /**
     * Agendamento manual do painel (telefone/balcão). Informe customerId de um cliente
     * existente ou customerName + customerPhone para localizar/criar pelo celular.
     * professionalId nulo = qualquer disponível (profissional logado cria só para si).
     * notifyCustomer nulo = avisar o cliente por WhatsApp.
     */
    public record CreateManualAppointmentRequest(UUID customerId, @Size(max = 120) String customerName, @Size(max = 32) String customerPhone,
                                                 @Size(max = 254) String customerEmail, UUID serviceId, UUID professionalId,
                                                 Instant startAt, Boolean notifyCustomer) {}

    /** Remarcação pela equipe. professionalId nulo mantém o profissional; anyProfessional libera qualquer um. */
    public record RescheduleManualAppointmentRequest(Instant startAt, UUID professionalId,
                                                     Boolean anyProfessional, Boolean notifyCustomer) {}
}
