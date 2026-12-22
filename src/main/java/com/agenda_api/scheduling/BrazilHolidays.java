package com.agenda_api.scheduling;

import java.time.LocalDate;

/**
 * Feriados nacionais do Brasil. Carnaval e Corpus Christi são ponto facultativo e não entram.
 * Por padrão ninguém trabalha nestes dias, a não ser que o profissional marque que vai trabalhar.
 */
public final class BrazilHolidays {

    private BrazilHolidays() {}

    public static boolean isNationalHoliday(LocalDate day) {
        return switch (day.getMonthValue() * 100 + day.getDayOfMonth()) {
            // 1/1, 21/4, 1/5, 7/9, 12/10, 2/11, 15/11, 20/11 (desde 2024) e 25/12
            case 101, 421, 501, 907, 1012, 1102, 1115, 1120, 1225 -> true;
            default -> day.equals(easter(day.getYear()).minusDays(2)); // Sexta-feira Santa
        };
    }

    /** Domingo de Páscoa (algoritmo gregoriano anônimo). */
    static LocalDate easter(int year) {
        int a = year % 19;
        int b = year / 100;
        int c = year % 100;
        int d = b / 4;
        int e = b % 4;
        int f = (b + 8) / 25;
        int g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4;
        int k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31;
        int day = ((h + l - 7 * m + 114) % 31) + 1;
        return LocalDate.of(year, month, day);
    }
}
