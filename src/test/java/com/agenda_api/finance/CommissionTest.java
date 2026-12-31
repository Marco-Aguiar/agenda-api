package com.agenda_api.finance;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommissionTest {

    @Test
    void casosConhecidos() {
        assertThat(Commission.split(4550, new BigDecimal("40"))).isEqualTo(new Commission(1820, 2730));
        // 333 x 33,33% = 110,9889 -> 111
        assertThat(Commission.split(333, new BigDecimal("33.33"))).isEqualTo(new Commission(111, 222));
        // meio centavo sobe para o profissional; a casa fica com o resto
        assertThat(Commission.split(1, new BigDecimal("50"))).isEqualTo(new Commission(1, 0));
        assertThat(Commission.split(25, new BigDecimal("50"))).isEqualTo(new Commission(13, 12));
        assertThat(Commission.split(5000, BigDecimal.ZERO)).isEqualTo(new Commission(0, 5000));
        assertThat(Commission.split(5000, new BigDecimal("100"))).isEqualTo(new Commission(5000, 0));
        assertThat(Commission.split(0, new BigDecimal("40"))).isEqualTo(new Commission(0, 0));
    }

    @Test
    void nuncaPerdeCentavoEEhDeterministico() {
        String[] percents = {"0", "0.01", "12.5", "33.33", "40", "50", "66.67", "99.99", "100"};
        for (String p : percents) {
            BigDecimal percent = new BigDecimal(p);
            for (int paid = 0; paid <= 20_000; paid++) {
                Commission split = Commission.split(paid, percent);
                assertThat(split.professionalCents() + split.houseCents()).as("%s%% de %d", p, paid).isEqualTo(paid);
                assertThat(split.professionalCents()).isBetween(0, paid);
                assertThat(Commission.split(paid, percent)).isEqualTo(split);
            }
        }
    }

    @Test
    void recusaValorNegativoEPercentualForaDaFaixa() {
        assertThatThrownBy(() -> Commission.split(-1, new BigDecimal("40"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Commission.split(100, new BigDecimal("100.01"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Commission.split(100, new BigDecimal("-1"))).isInstanceOf(IllegalArgumentException.class);
    }
}
