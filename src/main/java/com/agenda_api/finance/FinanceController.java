package com.agenda_api.finance;

import com.agenda_api.common.error.ApiException;
import com.agenda_api.finance.FinanceDtos.FinanceReport;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.UUID;

@RestController
@RequestMapping("/api/finance")
public class FinanceController {

    private final FinanceService service;

    public FinanceController(FinanceService service) {
        this.service = service;
    }

    /** from e to são datas (AAAA-MM-DD) no fuso do estabelecimento, inclusive. */
    @GetMapping("/report")
    public FinanceReport report(@RequestParam String from, @RequestParam String to,
                                @RequestParam(required = false) UUID professionalId) {
        try {
            return service.report(LocalDate.parse(from), LocalDate.parse(to), professionalId);
        } catch (DateTimeParseException e) {
            throw ApiException.badRequest("Datas inválidas. Use o formato AAAA-MM-DD");
        }
    }
}
