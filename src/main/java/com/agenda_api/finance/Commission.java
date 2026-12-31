package com.agenda_api.finance;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Divisão do valor pago entre profissional e casa, em centavos inteiros. A parte do profissional é
 * arredondada para o centavo mais próximo (meio centavo sobe) e a casa fica com o resto, então
 * profissional + casa é sempre exatamente o valor pago.
 */
public record Commission(int professionalCents, int houseCents) {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public static Commission split(int paidCents, BigDecimal percent) {
        if (paidCents < 0) throw new IllegalArgumentException("Valor pago não pode ser negativo");
        if (percent.signum() < 0 || percent.compareTo(HUNDRED) > 0) {
            throw new IllegalArgumentException("Percentual de comissão deve ficar entre 0 e 100");
        }
        int professional = BigDecimal.valueOf(paidCents).multiply(percent)
                .divide(HUNDRED, 0, RoundingMode.HALF_UP).intValueExact();
        return new Commission(professional, paidCents - professional);
    }
}
