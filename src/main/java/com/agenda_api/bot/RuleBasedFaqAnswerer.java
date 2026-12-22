package com.agenda_api.bot;

import com.agenda_api.catalog.CatalogDtos.CatalogItemView;
import com.agenda_api.catalog.CatalogService;
import com.agenda_api.common.Text;
import com.agenda_api.notification.MessageTemplates;
import com.agenda_api.professional.ServiceOffer;
import com.agenda_api.professional.ServiceOfferRepository;
import com.agenda_api.tenant.Tenant;
import com.agenda_api.tenant.TenantDtos.BusinessHourDto;
import com.agenda_api.tenant.TenantService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Responde preços, horário de funcionamento, endereço e contato com base no cadastro do estabelecimento.
 * Para respostas com IA, crie outra implementação de FaqAnswerer (ela substitui esta, se for a única @Primary).
 */
@Component
public class RuleBasedFaqAnswerer implements FaqAnswerer {

    private static final String[] DAYS = {"Domingo", "Segunda", "Terça", "Quarta", "Quinta", "Sexta", "Sábado"};

    private final TenantService tenants;
    private final CatalogService catalog;
    private final ServiceOfferRepository offers;

    public RuleBasedFaqAnswerer(TenantService tenants, CatalogService catalog, ServiceOfferRepository offers) {
        this.tenants = tenants;
        this.catalog = catalog;
        this.offers = offers;
    }

    @Override
    @Transactional(readOnly = true)
    public String answer(String question) {
        String q = Text.normalize(question);
        Tenant t = tenants.current();
        List<String> parts = new ArrayList<>();

        if (has(q, "preco", "valor", "quanto", "custa", "servico", "tabela")) parts.add(prices());
        if (has(q, "horario", "abre", "fecha", "funcion", "aberto", "hora")) parts.add(hours());
        if (has(q, "endereco", "onde", "local", "fica", "chegar", "rua")) {
            parts.add(t.getAddress() == null ? "O endereço ainda não foi informado." : "Endereço: " + t.getAddress());
        }
        if (has(q, "telefone", "contato", "ligar", "whatsapp", "falar")) {
            parts.add(t.getPhone() == null ? "O telefone de contato ainda não foi informado." : "Contato: " + t.getPhone());
        }
        if (parts.isEmpty()) {
            return "Posso ajudar com preços, horário de funcionamento, endereço e contato. "
                    + "Pergunte sobre um desses assuntos ou digite *menu* para voltar.";
        }
        return String.join("\n\n", parts) + "\n\nDigite *menu* para voltar.";
    }

    private String prices() {
        Map<UUID, IntSummaryStatistics> stats = offers.findAll().stream().filter(ServiceOffer::isActive)
                .collect(Collectors.groupingBy(ServiceOffer::getServiceId,
                        Collectors.summarizingInt(ServiceOffer::getPriceCents)));
        List<String> lines = new ArrayList<>();
        for (CatalogItemView item : catalog.list(true)) {
            IntSummaryStatistics s = stats.get(item.id());
            if (s == null) continue;
            lines.add("• " + item.name() + ": " + (s.getMin() == s.getMax()
                    ? MessageTemplates.money(s.getMin())
                    : MessageTemplates.money(s.getMin()) + " a " + MessageTemplates.money(s.getMax())));
        }
        return lines.isEmpty() ? "Os preços ainda não foram cadastrados." : "*Preços*\n" + String.join("\n", lines);
    }

    private String hours() {
        List<BusinessHourDto> hours = tenants.businessHours();
        if (hours.isEmpty()) return "O horário de funcionamento ainda não foi informado.";
        return "*Horário de funcionamento*\n" + hours.stream()
                .map(h -> DAYS[h.weekday()] + ": " + clock(h.openMin()) + " às " + clock(h.closeMin()))
                .collect(Collectors.joining("\n"));
    }

    private static String clock(int minutes) {
        return String.format("%02d:%02d", minutes / 60, minutes % 60);
    }

    private static boolean has(String text, String... words) {
        for (String w : words) {
            if (text.contains(w)) return true;
        }
        return false;
    }
}
