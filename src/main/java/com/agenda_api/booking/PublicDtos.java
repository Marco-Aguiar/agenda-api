
package com.agenda_api.booking;

import jakarta.validation.constraints.Size;
import com.agenda_api.appointment.AppointmentDtos.PublicAppointmentView;
import com.agenda_api.catalog.ItemKind;
import com.agenda_api.tenant.TenantDtos.BusinessHourDto;

import java.time.Instant;
import java.time.LocalDate;
import com.agenda_api.appointment.AvailabilityService.CalendarDay;
import java.util.List;
import java.util.UUID;

public final class PublicDtos {

    private PublicDtos() {}

    public record PublicOffer(UUID itemId, int durationMin, int priceCents) {}

    public record PublicProfessional(UUID id, String displayName, List<PublicOffer> offers) {}

    public record PublicItem(UUID id, String name, ItemKind kind, List<String> parts, int minPriceCents) {}

    public record PublicInfo(String name, String slug, String logoUrl, String primaryColor, String secondaryColor,
                             String address, String phone, String timezone, int minCancelNoticeMin,
                             List<BusinessHourDto> hours, List<PublicItem> items, List<PublicProfessional> professionals,
                             boolean bookingEnabled) {
        public PublicInfo withBookingEnabled(boolean enabled) {
            return new PublicInfo(name, slug, logoUrl, primaryColor, secondaryColor, address, phone, timezone,
                    minCancelNoticeMin, hours, items, professionals, enabled);
        }
    }

    public record CalendarResponse(String timezone, LocalDate from, List<CalendarDay> days) {}

    public record SlotView(UUID professionalId, String professionalName, Instant startAt, String localStart) {}

    public record AvailabilityResponse(boolean available, SlotView exact, List<SlotView> suggestions) {}

    /**
     * transactionalConsent: aceite necessário para agendar e receber as mensagens do agendamento.
     * marketingConsent: opcional, autoriza o contato de reativação. Só true grava; false ou ausente não revoga.
     * Os dois são gravados quando o agendamento é confirmado: aqui, se o cliente já está identificado
     * (confirmed=true na resposta), ou no /confirm, que precisa receber os mesmos campos.
     */
    public record HoldRequest(UUID itemId, UUID professionalId, @Size(max = 40) String at, @Size(max = 120) String name, @Size(max = 254) String email, @Size(max = 32) String phone,
                              Boolean transactionalConsent, Boolean marketingConsent) {}

    /**
     * confirmed=true: cliente já verificado, agendamento confirmado na hora — holdExpiresAt é null, customerToken preenchido.
     * confirmed=false: fluxo normal, precisa chamar /confirm com o código WhatsApp.
     */
    public record HoldResponse(UUID appointmentId, UUID professionalId, Instant startAt, Instant holdExpiresAt,
                                boolean confirmed, String customerToken) {
        public static HoldResponse pending(UUID appointmentId, UUID professionalId, Instant startAt, Instant holdExpiresAt) {
            return new HoldResponse(appointmentId, professionalId, startAt, holdExpiresAt, false, null);
        }
        public static HoldResponse confirmed(UUID appointmentId, UUID professionalId, Instant startAt, String token) {
            return new HoldResponse(appointmentId, professionalId, startAt, null, true, token);
        }
    }

    public record ConfirmRequest(@Size(max = 12) String code, Boolean transactionalConsent, Boolean marketingConsent) {}

    public record MarketingConsentRequest(Boolean granted) {}

    public record ConfirmResponse(String token, PublicAppointmentView appointment) {}

    public record AccessCodeRequest(@Size(max = 32) String phone) {}

    public record AccessCodeSent(boolean sent) {
        public AccessCodeSent() {
            this(true);
        }
    }

    public record AccessTokenRequest(@Size(max = 32) String phone, @Size(max = 12) String code) {}

    public record TokenResponse(String token) {}

    public record CustomerSession(UUID customerId, String name) {}

    public record RescheduleRequest(@Size(max = 40) String at, UUID professionalId, Boolean anyProfessional) {

        public boolean shouldUseAnyProfessional() {
            return Boolean.TRUE.equals(anyProfessional);
        }
    }
}
