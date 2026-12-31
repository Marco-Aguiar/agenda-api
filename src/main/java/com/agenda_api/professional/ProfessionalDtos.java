package com.agenda_api.professional;

import jakarta.validation.constraints.Size;
import com.agenda_api.scheduling.ProfessionalAgenda.ExceptionKind;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public final class ProfessionalDtos {

    private ProfessionalDtos() {}

    /** O dono cria o profissional com e-mail e senha iniciais de acesso. */
    public record CreateProfessionalRequest(@Size(max = 120) String displayName, @Size(max = 254) String email, @Size(max = 32) String phone, @Size(max = 256) String password) {}

    /** Dono que também atende: cria o próprio perfil profissional, sem segundo login. Nome é opcional. */
    public record CreateOwnProfessionalRequest(@Size(max = 120) String displayName) {}

    /** Campos nulos não são alterados. active só pode ser alterado pelo dono. */
    public record UpdateProfessionalRequest(@Size(max = 120) String displayName, Integer bufferMin, Integer slotStepMin, Boolean active) {}

    /** agendaSource NONE = sem fonte da agenda: fora do link público, do rodízio e do bot até escolher. */
    public record ProfessionalView(UUID id, UUID userId, String displayName, String email, int bufferMin,
                                   int slotStepMin, boolean active, BigDecimal commissionPercent,
                                   AgendaSourceService.Source agendaSource) {}

    /** Percentual do profissional sobre o valor pago: 0 a 100, com até 2 casas decimais. */
    public record UpdateCommissionRequest(BigDecimal commissionPercent) {}

    /** weekday: 0 = domingo ... 6 = sábado. Horários em minutos desde 00:00. */
    public record WorkWindowDto(int weekday, int startMin, int endMin) {}

    /** OFF sem minutos = folga o dia todo. WORK sem minutos = trabalha no horário padrão (feriado). */
    public record ExceptionRequest(LocalDate day, ExceptionKind kind, Integer startMin, Integer endMin) {}

    public record ExceptionView(UUID id, LocalDate day, ExceptionKind kind, Integer startMin, Integer endMin) {}

    public record OfferDto(UUID serviceId, int durationMin, int priceCents, boolean active) {}
}
