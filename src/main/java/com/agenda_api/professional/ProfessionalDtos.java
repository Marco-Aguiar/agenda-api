package com.agenda_api.professional;

import com.agenda_api.scheduling.ProfessionalAgenda.ExceptionKind;

import java.time.LocalDate;
import java.util.UUID;

public final class ProfessionalDtos {

    private ProfessionalDtos() {}

    /** O dono cria o profissional com e-mail e senha iniciais de acesso. */
    public record CreateProfessionalRequest(String displayName, String email, String phone, String password) {}

    /** Dono que também atende: cria o próprio perfil profissional, sem segundo login. Nome é opcional. */
    public record CreateOwnProfessionalRequest(String displayName) {}

    /** Campos nulos não são alterados. active só pode ser alterado pelo dono. */
    public record UpdateProfessionalRequest(String displayName, Integer bufferMin, Integer slotStepMin, Boolean active) {}

    public record ProfessionalView(UUID id, UUID userId, String displayName, String email, int bufferMin,
                                   int slotStepMin, boolean active) {}

    /** weekday: 0 = domingo ... 6 = sábado. Horários em minutos desde 00:00. */
    public record WorkWindowDto(int weekday, int startMin, int endMin) {}

    /** OFF sem minutos = folga o dia todo. WORK sem minutos = trabalha no horário padrão (feriado). */
    public record ExceptionRequest(LocalDate day, ExceptionKind kind, Integer startMin, Integer endMin) {}

    public record ExceptionView(UUID id, LocalDate day, ExceptionKind kind, Integer startMin, Integer endMin) {}

    public record OfferDto(UUID serviceId, int durationMin, int priceCents, boolean active) {}
}
