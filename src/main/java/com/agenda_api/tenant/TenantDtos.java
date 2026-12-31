package com.agenda_api.tenant;

import jakarta.validation.constraints.Size;
import com.agenda_api.notification.NotificationChannel;

import java.time.Instant;
import java.util.UUID;

public final class TenantDtos {

    private TenantDtos() {}

    public record TenantResponse(UUID id, String slug, String name, String timezone, String logoUrl,
                                 String primaryColor, String secondaryColor, String address, String phone,
                                 String whatsappPhoneId, int minCancelNoticeMin, int autoCompleteHours,
                                 Instant trialEndsAt) {

        static TenantResponse from(Tenant t) {
            return new TenantResponse(t.getId(), t.getSlug(), t.getName(), t.getTimezone(), t.getLogoUrl(),
                    t.getPrimaryColor(), t.getSecondaryColor(), t.getAddress(), t.getPhone(),
                    t.getWhatsappPhoneId(), t.getMinCancelNoticeMin(), t.getAutoCompleteHours(), t.getTrialEndsAt());
        }
    }

    /**
     * Campos nulos não são alterados. Para limpar um texto, envie "". whatsappPhoneId não é mais aceito aqui:
     * o número vem da conexão em /api/integrations/whatsapp (o campo da resposta é legado).
     */
    public record UpdateTenantRequest(@Size(max = 120) String name, @Size(max = 2048) String logoUrl, @Size(max = 16) String primaryColor, @Size(max = 16) String secondaryColor,
                                      @Size(max = 300) String address, @Size(max = 32) String phone,
                                      Integer minCancelNoticeMin, Integer autoCompleteHours) {}

    /** weekday: 0 = domingo ... 6 = sábado. Horários em minutos desde 00:00. */
    public record BusinessHourDto(int weekday, int openMin, int closeMin) {}

    public record ReminderRuleDto(int minutesBefore, NotificationChannel channel) {}
}
