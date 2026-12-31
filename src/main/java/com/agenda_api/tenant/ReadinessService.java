package com.agenda_api.tenant;

import com.agenda_api.catalog.CatalogItem;
import com.agenda_api.catalog.CatalogItemRepository;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.professional.AgendaSourceService;
import com.agenda_api.professional.Professional;
import com.agenda_api.professional.ProfessionalRepository;
import com.agenda_api.professional.ServiceOfferRepository;
import com.agenda_api.professional.WorkWindowRepository;
import com.agenda_api.whatsapp.WhatsAppConnectionService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * O estabelecimento atual já pode receber agendamentos pelo link público? Exige ao menos um profissional com
 * fonte da agenda definida (Google conectado ou agenda interna declarada) e o WhatsApp conectado.
 */
@Service
public class ReadinessService {

    public enum Requirement { SERVICES, PROFESSIONALS, PROFESSIONAL_SETUP, BUSINESS_HOURS, WHATSAPP }

    public record Readiness(boolean ready, List<Requirement> missing) {}

    private final TenantService tenants;
    private final CatalogItemRepository items;
    private final ProfessionalRepository professionals;
    private final ServiceOfferRepository offers;
    private final WorkWindowRepository windows;
    private final BusinessHourRepository hours;
    private final AgendaSourceService agendaSources;
    private final WhatsAppConnectionService whatsApp;

    public ReadinessService(TenantService tenants, CatalogItemRepository items, ProfessionalRepository professionals,
                            ServiceOfferRepository offers, WorkWindowRepository windows, BusinessHourRepository hours,
                            AgendaSourceService agendaSources, WhatsAppConnectionService whatsApp) {
        this.agendaSources = agendaSources;
        this.whatsApp = whatsApp;
        this.tenants = tenants;
        this.items = items;
        this.professionals = professionals;
        this.offers = offers;
        this.windows = windows;
        this.hours = hours;
    }

    @Transactional(readOnly = true)
    public Readiness assess() {
        Set<UUID> activeItems = items.findByActiveTrueOrderByNameAsc().stream().map(CatalogItem::getId)
                .collect(Collectors.toSet());
        Set<UUID> activeProfessionals = professionals.findByActiveTrueOrderByDisplayNameAsc().stream()
                .map(Professional::getId).collect(Collectors.toSet());
        Set<UUID> eligible = agendaSources.eligibleIds();
        List<UUID> offering = offers.findAll().stream()
                .filter(o -> o.isActive() && o.getDurationMin() > 0 && o.getPriceCents() >= 0
                        && activeItems.contains(o.getServiceId()) && activeProfessionals.contains(o.getProfessionalId())
                        && eligible.contains(o.getProfessionalId()))
                .map(o -> o.getProfessionalId()).distinct().toList();

        List<Requirement> missing = new ArrayList<>();
        if (activeItems.isEmpty()) missing.add(Requirement.SERVICES);
        if (activeProfessionals.isEmpty()) missing.add(Requirement.PROFESSIONALS);
        if (windows.findByProfessionalIdIn(offering).isEmpty()) missing.add(Requirement.PROFESSIONAL_SETUP);
        if (hours.count() == 0) missing.add(Requirement.BUSINESS_HOURS);
        if (!whatsApp.isActive()) missing.add(Requirement.WHATSAPP);
        return new Readiness(missing.isEmpty(), missing);
    }

    /**
     * 409 nas rotas públicas de agendamento. Sem @Transactional de propósito: a exceção não pode marcar
     * a transação de quem chama (confirm usa noRollbackFor).
     */
    public void requireBookingEnabled() {
        if (!assess().ready()) {
            throw ApiException.conflict("O agendamento online deste estabelecimento ainda não está liberado");
        }
    }
}
