package com.agenda_api.bot;

import com.agenda_api.common.Text;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Entende datas e horas digitadas pelo cliente: "amanhã 10:00", "15/03 14h30", "hoje 18h",
 * "sexta 9:30", "20/12/2027 11:00". O horário é obrigatório.
 */
public final class BotDateParser {

    private static final Pattern DATE = Pattern.compile("(\\d{1,2})/(\\d{1,2})(?:/(\\d{2,4}))?");
    private static final Pattern TIME = Pattern.compile("(?<!\\d)(\\d{1,2})(?::(\\d{2})|h(\\d{2})?)(?!\\d)");
    private static final Map<String, DayOfWeek> WEEKDAYS = Map.of(
            "segunda", DayOfWeek.MONDAY, "terca", DayOfWeek.TUESDAY, "quarta", DayOfWeek.WEDNESDAY,
            "quinta", DayOfWeek.THURSDAY, "sexta", DayOfWeek.FRIDAY, "sabado", DayOfWeek.SATURDAY,
            "domingo", DayOfWeek.SUNDAY);

    private BotDateParser() {}

    public static Optional<LocalDateTime> parse(String input, LocalDate today) {
        String text = Text.normalize(input);
        LocalDate date = null;

        Matcher dm = DATE.matcher(text);
        if (dm.find()) {
            date = dateFrom(dm, today);
            if (date == null) return Optional.empty();
            text = text.substring(0, dm.start()) + " " + text.substring(dm.end());
        } else if (text.contains("depois de amanha")) {
            date = today.plusDays(2);
        } else if (text.contains("amanha")) {
            date = today.plusDays(1);
        } else if (text.contains("hoje")) {
            date = today;
        } else {
            for (Map.Entry<String, DayOfWeek> e : WEEKDAYS.entrySet()) {
                if (text.contains(e.getKey())) {
                    int ahead = (e.getValue().getValue() - today.getDayOfWeek().getValue() + 7) % 7;
                    date = today.plusDays(ahead == 0 ? 7 : ahead);
                    break;
                }
            }
        }

        Matcher tm = TIME.matcher(text);
        if (!tm.find()) return Optional.empty();
        int hour = Integer.parseInt(tm.group(1));
        int minute = tm.group(2) != null ? Integer.parseInt(tm.group(2)) : tm.group(3) != null ? Integer.parseInt(tm.group(3)) : 0;
        if (hour > 23 || minute > 59) return Optional.empty();

        return Optional.of(LocalDateTime.of(date == null ? today : date, LocalTime.of(hour, minute)));
    }

    private static LocalDate dateFrom(Matcher m, LocalDate today) {
        try {
            int day = Integer.parseInt(m.group(1));
            int month = Integer.parseInt(m.group(2));
            if (m.group(3) != null) {
                int year = Integer.parseInt(m.group(3));
                return LocalDate.of(year < 100 ? 2000 + year : year, month, day);
            }
            LocalDate candidate = LocalDate.of(today.getYear(), month, day);
            return candidate.isBefore(today) ? candidate.plusYears(1) : candidate;
        } catch (DateTimeException e) {
            return null;
        }
    }
}
