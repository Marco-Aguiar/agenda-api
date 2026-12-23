package com.agenda_api.notification;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Textos das mensagens enviadas pelo sistema. */
public final class MessageTemplates {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd/MM 'às' HH:mm");

    private MessageTemplates() {}

    public static String when(Instant instant, ZoneId zone) {
        return WHEN.format(instant.atZone(zone));
    }

    public static String money(int cents) {
        return String.format(Locale.forLanguageTag("pt-BR"), "R$ %.2f", cents / 100.0);
    }

    public static String verificationCode(String code) {
        return "Seu código de verificação é " + code + ". Ele vale por 10 minutos. Não compartilhe com ninguém.";
    }

    public static String reminder(String business, String service, String professional, String when) {
        return "Lembrete: você tem " + service + " com " + professional + " em " + when + " na " + business
                + ". Se não puder comparecer, cancele ou remarque com antecedência.";
    }

    public static String blocked(String business) {
        return "Você foi bloqueado(a) para novos agendamentos na " + business + " por faltas sem aviso. "
                + "Para voltar a agendar, vá presencialmente ao estabelecimento no seu próximo atendimento.";
    }

    public static String staffNewBooking(String customer, String service, String when) {
        return "Novo agendamento: " + customer + " - " + service + " em " + when + ".";
    }

    public static String staffCancelledByCustomer(String customer, String service, String when, boolean late) {
        return "Cancelamento: " + customer + " cancelou " + service + " de " + when + "."
                + (late ? " O cancelamento foi fora da antecedência mínima e conta como falta." : "");
    }

    public static String staffRescheduledByCustomer(String customer, String service, String from, String to) {
        return "Remarcação: " + customer + " mudou " + service + " de " + from + " para " + to + ".";
    }

    public static String passwordResetSubject() {
        return "Redefinição de senha";
    }

    public static String passwordResetEmail(String link) {
        return "Você solicitou a redefinição de senha. Use o link abaixo (válido por 1 hora):\n\n" + link
                + "\n\nSe não foi você, ignore este e-mail.";
    }

    public static String bookingConfirmed(String business, String service, String professional, String when) {
        return "Agendamento confirmado! " + service + " com " + professional + " em " + when + " na " + business + ".";
    }

    public static String customerCancelledOwn(String service, String when) {
        return "Seu agendamento de " + service + " em " + when + " foi cancelado com sucesso.";
    }

    public static String customerRescheduled(String service, String from, String to) {
        return "Remarcação confirmada! " + service + " foi alterado de " + from + " para " + to + ".";
    }

    public static String cancelledByStaff(String business, String service, String when, List<String> suggestions) {
        StringBuilder sb = new StringBuilder("Seu agendamento de " + service + " em " + when + " na " + business
                + " precisou ser cancelado.");
        if (!suggestions.isEmpty()) {
            sb.append(" Horários disponíveis: ").append(String.join(", ", suggestions)).append(".");
        }
        return sb.append(" Responda aqui para reagendar.").toString();
    }
}
