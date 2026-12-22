package com.agenda_api.customer;

/** Nível de faltas de um cliente, calculado a partir das faltas acumuladas. */
public enum AbsenceLevel {
    NOVO_CLIENTE,
    NUNCA_FALTA,
    FALTA_RARAMENTE,
    FALTA_AS_VEZES,
    FALTA_COM_FREQUENCIA;

    /**
     * @param absences  faltas acumuladas (no-show, cancelamento ou remarcação fora da antecedência)
     * @param completed atendimentos concluídos
     */
    public static AbsenceLevel of(int absences, int completed) {
        if (absences <= 0) return completed > 0 ? NUNCA_FALTA : NOVO_CLIENTE;
        if (absences == 1) return FALTA_RARAMENTE;
        if (absences == 2) return FALTA_AS_VEZES;
        return FALTA_COM_FREQUENCIA;
    }
}
