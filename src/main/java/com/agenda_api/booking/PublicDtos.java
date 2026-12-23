
package com.agenda_api.booking;

import com.agenda_api.appointment.AppointmentDtos.PublicAppointmentView;
import com.agenda_api.catalog.ItemKind;
import com.agenda_api.tenant.TenantDtos.BusinessHourDto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class PublicDtos {

    private PublicDtos() {}

    public record PublicOffer(UUID itemId, int durationMin, int priceCents) {}

    public record PublicProfessional(UUID id, String displayName, List<PublicOffer> offers) {}

    public record PublicItem(UUID id, String name, ItemKind kind, List<String> parts, int minPriceCents) {}

    public record PublicInfo(String name, String slug, String logoUrl, String primaryColor, String secondaryColor,
                             String address, String phone, String timezone, int minCancelNoticeMin,
                             List<BusinessHourDto> hours, List<PublicItem> items, List<PublicProfessional> professionals) {}

    public record SlotView(UUID professionalId, String professionalName, Instant startAt, String localStart) {}

    public record AvailabilityResponse(boolean available, SlotView exact, List<SlotView> suggestions) {}

    public record HoldRequest(UUID itemId, UUID professionalId, String at, String name, String email, String phone) {}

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

    public record ConfirmRequest(String code) {}

    public record ConfirmResponse(String token, PublicAppointmentView appointment) {}

    public record AccessCodeRequest(String phone) {}

    public record AccessCodeSent(boolean sent) {
        public AccessCodeSent() {
            this(true);
        }
    }

    public record AccessTokenRequest(String phone, String code) {}

    public record TokenResponse(String token) {}

    public record RescheduleRequest(String at, UUID professionalId, Boolean anyProfessional) {

        public boolean shouldUseAnyProfessional() {
            return Boolean.TRUE.equals(anyProfessional);
        }
    }
}
