package com.agenda_api.notification;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Nomes dos templates aprovados na Meta.
 *
 * A chave interna é estável no código; o nome real pode mudar por ambiente
 * sem recompilar. Template vazio faz o envio falhar de forma explícita, em
 * vez de cair para texto livre fora da janela de 24h.
 */
@Component
public class WhatsAppTemplateConfig {

    public static final String VERIFICATION_CODE = "VERIFICATION_CODE";
    public static final String BOOKING_CONFIRMED = "BOOKING_CONFIRMED";
    public static final String BOOKING_REMINDER = "BOOKING_REMINDER";
    public static final String BOOKING_CANCELLED_BY_STAFF = "BOOKING_CANCELLED_BY_STAFF";
    public static final String BOOKING_CANCELLED_BY_CUSTOMER = "BOOKING_CANCELLED_BY_CUSTOMER";
    public static final String BOOKING_RESCHEDULED = "BOOKING_RESCHEDULED";
    public static final String CUSTOMER_BLOCKED = "CUSTOMER_BLOCKED";
    public static final String STAFF_BOOKING_CREATED = "STAFF_BOOKING_CREATED";
    public static final String STAFF_BOOKING_CANCELLED_BY_CUSTOMER = "STAFF_BOOKING_CANCELLED_BY_CUSTOMER";
    public static final String STAFF_BOOKING_RESCHEDULED = "STAFF_BOOKING_RESCHEDULED";

    private final String language;
    private final Map<String, String> templates;

    public WhatsAppTemplateConfig(
            @Value("${agenda.whatsapp.templates.language:pt_BR}") String language,
            @Value("${agenda.whatsapp.templates.verification-code:}") String verificationCode,
            @Value("${agenda.whatsapp.templates.booking-confirmed:}") String bookingConfirmed,
            @Value("${agenda.whatsapp.templates.booking-reminder:}") String bookingReminder,
            @Value("${agenda.whatsapp.templates.booking-cancelled-by-staff:}") String bookingCancelledByStaff,
            @Value("${agenda.whatsapp.templates.booking-cancelled-by-customer:}") String bookingCancelledByCustomer,
            @Value("${agenda.whatsapp.templates.booking-rescheduled:}") String bookingRescheduled,
            @Value("${agenda.whatsapp.templates.customer-blocked:}") String customerBlocked,
            @Value("${agenda.whatsapp.templates.staff-booking-created:}") String staffBookingCreated,
            @Value("${agenda.whatsapp.templates.staff-booking-cancelled-by-customer:}") String staffBookingCancelledByCustomer,
            @Value("${agenda.whatsapp.templates.staff-booking-rescheduled:}") String staffBookingRescheduled) {
        this.language = language;
        this.templates = Map.of(
                VERIFICATION_CODE, verificationCode,
                BOOKING_CONFIRMED, bookingConfirmed,
                BOOKING_REMINDER, bookingReminder,
                BOOKING_CANCELLED_BY_STAFF, bookingCancelledByStaff,
                BOOKING_CANCELLED_BY_CUSTOMER, bookingCancelledByCustomer,
                BOOKING_RESCHEDULED, bookingRescheduled,
                CUSTOMER_BLOCKED, customerBlocked,
                STAFF_BOOKING_CREATED, staffBookingCreated,
                STAFF_BOOKING_CANCELLED_BY_CUSTOMER, staffBookingCancelledByCustomer,
                STAFF_BOOKING_RESCHEDULED, staffBookingRescheduled);
    }

    public String language() {
        return language;
    }

    public String templateName(String key) {
        String name = templates.get(key);
        if (name == null || name.isBlank()) {
            throw new IllegalStateException("Template do WhatsApp não configurado: " + key);
        }
        return name;
    }
}
