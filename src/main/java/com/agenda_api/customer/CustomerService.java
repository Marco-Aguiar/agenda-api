package com.agenda_api.customer;

import com.agenda_api.appointment.AppointmentRepository;
import com.agenda_api.appointment.AppointmentStatus;
import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.common.PhoneNumbers;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.notification.MessageTemplates;
import com.agenda_api.notification.NotificationService;
import com.agenda_api.notification.WhatsAppTemplateConfig;
import com.agenda_api.professional.ProfessionalService;
import com.agenda_api.tenant.TenantService;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

@Service
public class CustomerService {

    private static final int MAX_PAGE_SIZE = 100;

    private final CustomerRepository customers;
    private final CustomerBlockRepository blocks;
    private final AppointmentRepository appointments;
    private final ProfessionalService professionalService;
    private final NotificationService notifications;
    private final TenantService tenants;
    private final Clock clock;

    public CustomerService(CustomerRepository customers, CustomerBlockRepository blocks,
                           AppointmentRepository appointments, ProfessionalService professionalService,
                           NotificationService notifications, TenantService tenants, Clock clock) {
        this.customers = customers;
        this.blocks = blocks;
        this.appointments = appointments;
        this.professionalService = professionalService;
        this.notifications = notifications;
        this.tenants = tenants;
        this.clock = clock;
    }

    /** O dono vê todos os clientes; o profissional vê só quem já atendeu (ou vai atender) com ele. */
    @Transactional(readOnly = true)
    public List<CustomerResponse> search(String term, int page, int size) {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        String clean = term == null ? "" : term.trim();
        var pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE));
        UUID own = professionalService.currentProfessionalId();
        List<Customer> found = own == null ? customers.search(clean, pageable)
                : customers.searchForProfessional(clean, own, pageable);
        var blockedIds = blocks.findByCustomerIdInAndUnblockedAtIsNull(found.stream().map(Customer::getId).toList())
                .stream().map(CustomerBlock::getCustomerId).toList();
        return found.stream().map(c -> toResponse(c, blockedIds.contains(c.getId()))).toList();
    }

    @Transactional(readOnly = true)
    public CustomerResponse get(UUID id) {
        Customer c = visible(id);
        return toResponse(c, isBlocked(id));
    }

    @Transactional
    public CustomerResponse block(UUID id) {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        Customer c = visible(id);
        if (isBlocked(id)) throw ApiException.conflict("Este cliente já está bloqueado");
        blocks.saveAndFlush(new CustomerBlock(TenantContext.require(), id, me.subjectId()));
        String business = tenants.current().getName();
        notifications.toCustomerTemplate(id, "CUSTOMER_BLOCKED", null, MessageTemplates.blocked(business),
                WhatsAppTemplateConfig.CUSTOMER_BLOCKED, List.of(business));
        return toResponse(c, true);
    }

    @Transactional
    public CustomerResponse unblock(UUID id) {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        Customer c = visible(id);
        CustomerBlock block = blocks.findByCustomerIdAndUnblockedAtIsNull(id)
                .orElseThrow(() -> ApiException.conflict("Este cliente não está bloqueado"));
        block.unblock(me.subjectId(), clock.instant());
        blocks.saveAndFlush(block);
        return toResponse(c, false);
    }

    @Transactional(readOnly = true)
    public boolean isBlocked(UUID customerId) {
        return blocks.findByCustomerIdAndUnblockedAtIsNull(customerId).isPresent();
    }

    /** Fluxo de agendamento (link público e bot): reaproveita o cliente pelo celular ou cria um novo. */
    @Transactional
    public Customer findOrCreate(String name, String email, String phone) {
        String normalized = PhoneNumbers.normalize(phone);
        Customer existing = customers.findByPhone(normalized).orElse(null);
        if (existing != null) {
            if (existing.getEmail() == null && email != null && !email.isBlank()) existing.setEmail(email.trim());
            return existing;
        }
        String cleanName = name == null || name.isBlank() ? "Cliente" : name.trim();
        String cleanEmail = email == null || email.isBlank() ? null : email.trim();
        return customers.saveAndFlush(new Customer(TenantContext.require(), cleanName, cleanEmail, normalized));
    }

    @Transactional(readOnly = true)
    public Customer require(UUID id) {
        return customers.findById(id).orElseThrow(() -> ApiException.notFound("Cliente não encontrado"));
    }

    @Transactional(readOnly = true)
    public Customer findByPhone(String phone) {
        return customers.findByPhone(PhoneNumbers.normalize(phone)).orElse(null);
    }

    public AbsenceLevel levelOf(Customer c) {
        long completed = appointments.countByCustomerIdAndStatus(c.getId(), AppointmentStatus.COMPLETED);
        return AbsenceLevel.of(c.getAbsenceCount(), (int) completed);
    }

    private CustomerResponse toResponse(Customer c, boolean blocked) {
        return CustomerResponse.from(c, levelOf(c), blocked);
    }

    private Customer visible(UUID id) {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        Customer c = require(id);
        UUID own = professionalService.currentProfessionalId();
        if (own != null && !appointments.existsByCustomerIdAndProfessionalId(id, own)) {
            throw ApiException.forbidden("Este cliente não é seu");
        }
        return c;
    }
}
