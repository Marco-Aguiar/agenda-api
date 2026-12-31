package com.agenda_api.reactivation;

import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.auth.UserAccount;
import com.agenda_api.auth.UserRepository;
import com.agenda_api.catalog.CatalogItem;
import com.agenda_api.catalog.CatalogItemRepository;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.customer.Customer;
import com.agenda_api.customer.CustomerRepository;
import com.agenda_api.customer.CustomerService;
import com.agenda_api.appointment.AppointmentSource;
import com.agenda_api.legal.ConsentService;
import com.agenda_api.legal.ConsentType;
import com.agenda_api.professional.ProfessionalService;
import com.agenda_api.reactivation.ReactivationDtos.ContactView;
import com.agenda_api.reactivation.ReactivationDtos.InactiveCustomer;
import com.agenda_api.reactivation.ReactivationDtos.ReactivationStatus;
import com.agenda_api.reactivation.ReactivationDtos.TopService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Clientes sumidos e o controle manual de reativação (contatado / não quer ser chamado).
 * Nada é enviado por aqui: a lista serve para a equipe chamar o cliente por conta própria.
 */
@Service
public class ReactivationService {

    /** Um corte de cabelo costuma se repetir em 3 a 5 semanas; 45 dias sem vir já é fora do ciclo. */
    public static final int DEFAULT_DAYS = 45;
    /** Prazo mínimo sugerido entre dois contatos com o mesmo cliente. */
    public static final int DEFAULT_RECONTACT_DAYS = 30;
    private static final int MAX_PAGE_SIZE = 100;

    private final CustomerRepository customers;
    private final CustomerService customerService;
    private final ReactivationContactRepository contacts;
    private final ProfessionalService professionalService;
    private final CatalogItemRepository catalogItems;
    private final UserRepository users;
    private final Clock clock;
    private final ConsentService consents;

    public ReactivationService(CustomerRepository customers, CustomerService customerService,
                               ReactivationContactRepository contacts, ProfessionalService professionalService,
                               CatalogItemRepository catalogItems, UserRepository users, Clock clock,
                               ConsentService consents) {
        this.consents = consents;
        this.customers = customers;
        this.customerService = customerService;
        this.contacts = contacts;
        this.professionalService = professionalService;
        this.catalogItems = catalogItems;
        this.users = users;
        this.clock = clock;
    }

    /** Dono e gerente veem todos; o profissional, só quem já atendeu (e com os números dele). */
    @Transactional(readOnly = true)
    public List<InactiveCustomer> inactive(int days, boolean includeNeverVisited, String sort, int recontactDays,
                                           boolean eligibleOnly, int page, int size) {
        UUID own = professionalService.currentProfessionalId(); // também exige usuário da equipe
        if (days < 1 || days > 3650) throw ApiException.badRequest("Informe 'days' entre 1 e 3650");
        if (recontactDays < 0 || recontactDays > 365) {
            throw ApiException.badRequest("Informe 'recontactDays' entre 0 e 365");
        }
        if (!sort.equals("days") && !sort.equals("spent")) {
            throw ApiException.badRequest("Ordenação inválida. Use sort=days ou sort=spent");
        }
        int limit = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        Instant now = clock.instant();
        List<Object[]> rows = customers.findInactive(TenantContext.require().toString(),
                own == null ? null : own.toString(), now, now.minus(Duration.ofDays(days)),
                now.minus(Duration.ofDays(recontactDays)), includeNeverVisited, eligibleOnly, sort.equals("spent"),
                limit, Math.max(page, 0) * limit);

        Map<UUID, String> services = catalogItems.findAllById(ids(rows, 7)).stream()
                .collect(Collectors.toMap(CatalogItem::getId, CatalogItem::getName));
        Map<UUID, String> staff = userNames(ids(rows, 9));
        return rows.stream().map(r -> {
            Instant lastVisit = instant(r[4]);
            UUID service = (UUID) r[7];
            return new InactiveCustomer((UUID) r[0], (String) r[1], (String) r[2], lastVisit == null, lastVisit,
                    lastVisit == null ? null : Duration.between(lastVisit, now).toDays(), instant(r[3]),
                    ((Number) r[5]).longValue(), ((Number) r[6]).longValue(),
                    service == null ? null : new TopService(service, services.get(service)),
                    instant(r[8]), staff.get((UUID) r[9]), (Boolean) r[10], (Boolean) r[10]);
        }).toList();
    }

    /** Marca que alguém da equipe chamou o cliente agora: ele sai da lista pelo prazo de novo contato. */
    @Transactional
    public ContactView markContacted(UUID customerId, String note) {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        Customer customer = customerService.requireVisible(customerId);
        if (customer.getReactivationOptOutAt() != null) {
            throw ApiException.conflict("Este cliente pediu para não ser chamado");
        }
        if (!consents.hasActive(customerId, ConsentType.MARKETING)) {
            throw ApiException.conflict("Este cliente não autorizou contato de reativação");
        }
        String clean = note == null || note.isBlank() ? null : note.trim();
        if (clean != null && clean.length() > 500) {
            throw ApiException.badRequest("A observação aceita no máximo 500 caracteres");
        }
        ReactivationContact saved = contacts.saveAndFlush(new ReactivationContact(TenantContext.require(),
                customerId, me.subjectId(), clock.instant(), clean));
        return view(saved, userNames(List.of(me.subjectId())));
    }

    /** Qualquer um da equipe registra o pedido de não ser chamado; só dono ou gerente desfaz. */
    @Transactional
    public ReactivationStatus setOptOut(UUID customerId, Boolean optOut) {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        Customer customer = customerService.requireVisible(customerId);
        if (optOut == null) throw ApiException.badRequest("Informe optOut (true ou false)");
        if (optOut && customer.getReactivationOptOutAt() == null) {
            customer.setReactivationOptOut(clock.instant(), me.subjectId());
            // Pedir para não ser chamado é revogar o consentimento de marketing.
            consents.revoke(customerId, ConsentType.MARKETING, AppointmentSource.PANEL, me.subjectId());
        } else if (!optOut && customer.getReactivationOptOutAt() != null) {
            if (me.role() == Role.PROFESSIONAL) {
                throw ApiException.forbidden("Só o dono ou o gerente pode liberar um cliente que pediu para não ser chamado");
            }
            customer.setReactivationOptOut(null, null);
        }
        customers.saveAndFlush(customer);
        return status(customer);
    }

    @Transactional(readOnly = true)
    public ReactivationStatus status(UUID customerId) {
        return status(customerService.requireVisible(customerId));
    }

    private ReactivationStatus status(Customer c) {
        List<ReactivationContact> list = contacts.findByCustomerIdOrderByContactedAtDesc(c.getId());
        List<UUID> userIds = new java.util.ArrayList<>(list.stream().map(ReactivationContact::getContactedBy).toList());
        if (c.getReactivationOptOutBy() != null) userIds.add(c.getReactivationOptOutBy());
        Map<UUID, String> names = userNames(userIds);
        return new ReactivationStatus(c.getId(), c.getReactivationOptOutAt() != null, c.getReactivationOptOutAt(),
                names.get(c.getReactivationOptOutBy()),
                list.isEmpty() ? null : list.get(0).getContactedAt(), list.stream().map(rc -> view(rc, names)).toList());
    }

    private static ContactView view(ReactivationContact rc, Map<UUID, String> names) {
        return new ContactView(rc.getId(), rc.getContactedAt(), rc.getContactedBy(), names.get(rc.getContactedBy()),
                rc.getNote());
    }

    private Map<UUID, String> userNames(Collection<UUID> ids) {
        return users.findAllById(ids.stream().distinct().toList()).stream()
                .collect(Collectors.toMap(UserAccount::getId, UserAccount::getName));
    }

    private static List<UUID> ids(List<Object[]> rows, int column) {
        return rows.stream().map(r -> (UUID) r[column]).filter(Objects::nonNull).distinct().toList();
    }

    /** O driver pode devolver timestamptz de SQL nativo em mais de um tipo. */
    private static Instant instant(Object value) {
        if (value == null) return null;
        if (value instanceof Instant i) return i;
        if (value instanceof OffsetDateTime o) return o.toInstant();
        if (value instanceof Timestamp t) return t.toInstant();
        throw new IllegalStateException("Tipo de data inesperado: " + value.getClass());
    }
}
