package com.agenda_api.scheduling;

import com.agenda_api.scheduling.ProfessionalAgenda.BookedPeriod;
import com.agenda_api.scheduling.ProfessionalAgenda.ExceptionKind;
import com.agenda_api.scheduling.ProfessionalAgenda.ScheduleException;
import com.agenda_api.scheduling.ProfessionalAgenda.WorkWindow;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Cenários em America/Sao_Paulo (UTC-3, sem horário de verão em 2027).
 * "Agora" = segunda 11/01/2027 09:00 local. O dia pedido é terça 12/01/2027, então 10:00 local = 13:00Z.
 */
class SlotFinderTest {

    static final ZoneId SP = ZoneId.of("America/Sao_Paulo");
    static final Instant NOW = Instant.parse("2027-01-11T12:00:00Z");
    static final UUID JOAO = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    static final UUID PEDRO = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    static final LocalDate TERCA = LocalDate.of(2027, 1, 12);

    /** Segunda a sexta, 09:00-18:00, serviço de 30 min e grade de 30 min. */
    static ProfessionalAgenda agenda(UUID id, int buffer, List<ScheduleException> exceptions, List<BookedPeriod> booked) {
        List<WorkWindow> windows = IntStream.rangeClosed(1, 5).mapToObj(d -> new WorkWindow(d, 540, 1080)).toList();
        return new ProfessionalAgenda(id, SP, 30, buffer, 30, windows, exceptions, booked);
    }

    static ProfessionalAgenda agenda(UUID id, List<BookedPeriod> booked) {
        return agenda(id, 0, List.of(), booked);
    }

    static BookedPeriod booked(String start, String end) {
        return new BookedPeriod(Instant.parse(start), Instant.parse(end));
    }

    static List<Instant> starts(SlotFinder.Result r) {
        return r.suggestions().stream().map(SlotFinder.Slot::start).toList();
    }

    static List<Instant> instants(String... values) {
        return java.util.Arrays.stream(values).map(Instant::parse).toList();
    }

    @Test
    void horarioLivreRetornaExato() {
        var r = SlotFinder.search(List.of(agenda(JOAO, List.of())), JOAO, Instant.parse("2027-01-12T13:00:00Z"), NOW);
        assertTrue(r.available());
        assertEquals(new SlotFinder.Slot(JOAO, Instant.parse("2027-01-12T13:00:00Z")), r.exact());
        assertTrue(r.suggestions().isEmpty());
    }

    @Test
    void horarioOcupadoSugereOsTresProximosDepois() {
        var a = agenda(JOAO, List.of(booked("2027-01-12T13:00:00Z", "2027-01-12T13:30:00Z")));
        var r = SlotFinder.search(List.of(a), JOAO, Instant.parse("2027-01-12T13:00:00Z"), NOW);
        assertNull(r.exact());
        assertEquals(instants("2027-01-12T13:30:00Z", "2027-01-12T14:00:00Z", "2027-01-12T14:30:00Z"), starts(r));
    }

    @Test
    void horarioForaDaGradeNaoEhExato() {
        var r = SlotFinder.search(List.of(agenda(JOAO, List.of())), JOAO, Instant.parse("2027-01-12T13:10:00Z"), NOW);
        assertNull(r.exact());
        assertEquals(instants("2027-01-12T13:30:00Z", "2027-01-12T14:00:00Z", "2027-01-12T14:30:00Z"), starts(r));
    }

    @Test
    void pedidoAntesDoExpedienteSugereAPartirDaAbertura() {
        var r = SlotFinder.search(List.of(agenda(JOAO, List.of())), JOAO, Instant.parse("2027-01-12T11:00:00Z"), NOW);
        assertEquals(instants("2027-01-12T12:00:00Z", "2027-01-12T12:30:00Z", "2027-01-12T13:00:00Z"), starts(r));
    }

    @Test
    void respeitaAntecedenciaMinimaDeUmaHora() {
        Instant agora = Instant.parse("2027-01-12T12:00:00Z"); // terça 09:00 local
        var r = SlotFinder.search(List.of(agenda(JOAO, List.of())), JOAO, Instant.parse("2027-01-12T12:30:00Z"), agora);
        assertEquals(instants("2027-01-12T13:00:00Z", "2027-01-12T13:30:00Z", "2027-01-12T14:00:00Z"), starts(r));
    }

    @Test
    void intervaloEntreAtendimentosBloqueiaOHorarioSeguinte() {
        // atendimento 10:00-10:30 + 15 min de intervalo ocupa até 10:45
        var a = agenda(JOAO, 15, List.of(), List.of(booked("2027-01-12T13:00:00Z", "2027-01-12T13:45:00Z")));
        var r = SlotFinder.search(List.of(a), JOAO, Instant.parse("2027-01-12T13:00:00Z"), NOW);
        assertEquals(instants("2027-01-12T14:00:00Z", "2027-01-12T14:30:00Z", "2027-01-12T15:00:00Z"), starts(r));
    }

    @Test
    void folgaDoDiaInteiroPulaParaOProximoDia() {
        var folga = new ScheduleException(TERCA, ExceptionKind.OFF, null, null);
        var a = agenda(JOAO, 0, List.of(folga), List.of());
        var r = SlotFinder.search(List.of(a), JOAO, Instant.parse("2027-01-12T13:00:00Z"), NOW);
        assertEquals(instants("2027-01-13T12:00:00Z", "2027-01-13T12:30:00Z", "2027-01-13T13:00:00Z"), starts(r));
    }

    @Test
    void folgaParcialRetomaNaGradeOriginal() {
        var folga = new ScheduleException(TERCA, ExceptionKind.OFF, 720, 810); // 12:00-13:30
        var a = agenda(JOAO, 0, List.of(folga), List.of());
        var r = SlotFinder.search(List.of(a), JOAO, Instant.parse("2027-01-12T15:00:00Z"), NOW);
        assertEquals(instants("2027-01-12T16:30:00Z", "2027-01-12T17:00:00Z", "2027-01-12T17:30:00Z"), starts(r));
    }

    @Test
    void naoOfereceDepoisDe30Dias() {
        var r = SlotFinder.search(List.of(agenda(JOAO, List.of())), JOAO, Instant.parse("2027-03-01T13:00:00Z"), NOW);
        assertFalse(r.available());
        assertTrue(r.suggestions().isEmpty());
    }

    @Test
    void qualquerDisponivelEmpateVaiParaOPrimeiroDaOrdemDoRodizio() {
        var joao = agenda(JOAO, List.of(booked("2027-01-12T18:00:00Z", "2027-01-12T18:30:00Z")));
        var pedro = agenda(PEDRO, List.of());
        Instant at = Instant.parse("2027-01-12T13:00:00Z");
        assertEquals(new SlotFinder.Slot(JOAO, at), SlotFinder.search(List.of(joao, pedro), null, at, NOW).exact());
        assertEquals(new SlotFinder.Slot(PEDRO, at), SlotFinder.search(List.of(pedro, joao), null, at, NOW).exact());
    }

    @Test
    void qualquerDisponivelEscolheQuemTemOHorarioLivre() {
        var joao = agenda(JOAO, List.of());
        var pedro = agenda(PEDRO, List.of(booked("2027-01-12T13:00:00Z", "2027-01-12T13:30:00Z")));
        var r = SlotFinder.search(List.of(pedro, joao), null, Instant.parse("2027-01-12T13:00:00Z"), NOW);
        assertEquals(new SlotFinder.Slot(JOAO, Instant.parse("2027-01-12T13:00:00Z")), r.exact());
    }

    @Test
    void profissionalPreferidoVemPrimeiroNasSugestoes() {
        var joao = agenda(JOAO, List.of(booked("2027-01-12T13:00:00Z", "2027-01-12T13:30:00Z")));
        var pedro = agenda(PEDRO, List.of());
        var r = SlotFinder.search(List.of(joao, pedro), JOAO, Instant.parse("2027-01-12T13:00:00Z"), NOW);
        assertNull(r.exact());
        assertEquals(3, r.suggestions().size());
        assertTrue(r.suggestions().stream().allMatch(s -> s.professionalId().equals(JOAO)));
        assertEquals(Instant.parse("2027-01-12T13:30:00Z"), r.suggestions().get(0).start());
    }

    @Test
    void completaComOutrosProfissionaisQuandoOPreferidoTemPoucosHorarios() {
        // João só trabalha na terça 12/01, das 09:00 às 11:00, e já tem o horário das 10:00.
        var excecao = new ScheduleException(TERCA, ExceptionKind.WORK, 540, 660);
        var joao = new ProfessionalAgenda(JOAO, SP, 30, 0, 30, List.of(), List.of(excecao),
                List.of(booked("2027-01-12T13:00:00Z", "2027-01-12T13:30:00Z")));
        var pedro = agenda(PEDRO, List.of());
        var r = SlotFinder.search(List.of(joao, pedro), JOAO, Instant.parse("2027-01-12T13:00:00Z"), NOW);
        assertEquals(3, r.suggestions().size());
        assertEquals(new SlotFinder.Slot(JOAO, Instant.parse("2027-01-12T13:30:00Z")), r.suggestions().get(0));
        assertEquals(new SlotFinder.Slot(PEDRO, Instant.parse("2027-01-12T13:00:00Z")), r.suggestions().get(1));
    }

    // ---- prioridade do profissional preferido: 7 dias ----

    /** João só trabalha em 25/01 (13 dias depois do pedido), das 09:00 às 10:00. */
    static ProfessionalAgenda joaoSoDia25() {
        var excecao = new ScheduleException(LocalDate.of(2027, 1, 25), ExceptionKind.WORK, 540, 600);
        return new ProfessionalAgenda(JOAO, SP, 30, 0, 30, List.of(), List.of(excecao), List.of());
    }

    @Test
    void preferidoSoDepoisDe7DiasCedeParaOutroProfissional() {
        var r = SlotFinder.search(List.of(joaoSoDia25(), agenda(PEDRO, List.of())), JOAO,
                Instant.parse("2027-01-12T13:00:00Z"), NOW);
        assertNull(r.exact()); // o horário está livre, mas com o Pedro, não com o João
        assertEquals(3, r.suggestions().size());
        assertTrue(r.suggestions().stream().allMatch(s -> s.professionalId().equals(PEDRO)));
        assertEquals(Instant.parse("2027-01-12T13:00:00Z"), r.suggestions().get(0).start());
    }

    @Test
    void preferidoSoDepoisDe7DiasAindaApareceSeNaoHouverOutro() {
        var r = SlotFinder.search(List.of(joaoSoDia25()), JOAO, Instant.parse("2027-01-12T13:00:00Z"), NOW);
        assertNull(r.exact());
        assertEquals(instants("2027-01-25T12:00:00Z", "2027-01-25T12:30:00Z"), starts(r));
    }

    // ---- feriado nacional: 07/09/2027 é terça ----

    static final Instant NOW_SETEMBRO = Instant.parse("2027-09-01T12:00:00Z");
    static final LocalDate SETE_DE_SETEMBRO = LocalDate.of(2027, 9, 7);

    @Test
    void feriadoNacionalNaoTemExpedienteSalvoSeOProfissionalMarcar() {
        var r = SlotFinder.search(List.of(agenda(JOAO, List.of())), JOAO,
                Instant.parse("2027-09-07T13:00:00Z"), NOW_SETEMBRO);
        assertNull(r.exact());
        assertEquals(instants("2027-09-08T12:00:00Z", "2027-09-08T12:30:00Z", "2027-09-08T13:00:00Z"), starts(r));
    }

    @Test
    void profissionalPodeMarcarQueTrabalhaNoFeriado() {
        var trabalha = new ScheduleException(SETE_DE_SETEMBRO, ExceptionKind.WORK, null, null);
        var r = SlotFinder.search(List.of(agenda(JOAO, 0, List.of(trabalha), List.of())), JOAO,
                Instant.parse("2027-09-07T13:00:00Z"), NOW_SETEMBRO);
        assertTrue(r.available());
    }

    @Test
    void trabalhoNoFeriadoComHorarioProprio() {
        var trabalha = new ScheduleException(SETE_DE_SETEMBRO, ExceptionKind.WORK, 600, 720); // 10:00-12:00
        var r = SlotFinder.search(List.of(agenda(JOAO, 0, List.of(trabalha), List.of())), JOAO,
                Instant.parse("2027-09-07T12:00:00Z"), NOW_SETEMBRO); // pede 09:00
        assertEquals(instants("2027-09-07T13:00:00Z", "2027-09-07T13:30:00Z", "2027-09-07T14:00:00Z"), starts(r));
    }
}
