package com.agenda_api.professional;

import com.agenda_api.appointment.AppointmentRepository;
import com.agenda_api.appointment.AppointmentStatus;
import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.PasswordHasher;
import com.agenda_api.auth.Role;
import com.agenda_api.auth.UserAccount;
import com.agenda_api.auth.UserRepository;
import com.agenda_api.catalog.CatalogService;
import com.agenda_api.common.PhoneNumbers;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.professional.ProfessionalDtos.UpdateCommissionRequest;
import com.agenda_api.professional.ProfessionalDtos.CreateProfessionalRequest;
import com.agenda_api.professional.ProfessionalDtos.ExceptionRequest;
import com.agenda_api.professional.ProfessionalDtos.ExceptionView;
import com.agenda_api.professional.ProfessionalDtos.OfferDto;
import com.agenda_api.professional.ProfessionalDtos.ProfessionalView;
import com.agenda_api.professional.ProfessionalDtos.UpdateProfessionalRequest;
import com.agenda_api.professional.ProfessionalDtos.WorkWindowDto;
import com.agenda_api.scheduling.ProfessionalAgenda.ExceptionKind;
import com.agenda_api.rotation.RotationService;
import com.agenda_api.tenant.TenantService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class ProfessionalService {

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final ProfessionalRepository professionals;
    private final UserRepository users;
    private final WorkWindowRepository windows;
    private final ScheduleExceptionRepository exceptions;
    private final ServiceOfferRepository offers;
    private final AppointmentRepository appointments;
    private final CatalogService catalog;
    private final TenantService tenants;
    private final RotationService rotation;
    private final AgendaSourceService agendaSources;

    public ProfessionalService(ProfessionalRepository professionals, UserRepository users, WorkWindowRepository windows,
                               ScheduleExceptionRepository exceptions, ServiceOfferRepository offers,
                               AppointmentRepository appointments, CatalogService catalog, TenantService tenants,
                               RotationService rotation, AgendaSourceService agendaSources) {
        this.rotation = rotation;
        this.agendaSources = agendaSources;
        this.professionals = professionals;
        this.users = users;
        this.windows = windows;
        this.exceptions = exceptions;
        this.offers = offers;
        this.appointments = appointments;
        this.catalog = catalog;
        this.tenants = tenants;
    }

    // ------------------------------------------------------------------ equipe

    @Transactional
    @CacheEvict(value = "publicInfo", key = "T(com.agenda_api.common.tenant.TenantContext).require().toString()")
    public ProfessionalView create(CreateProfessionalRequest r) {
        CurrentUser.requireRole(Role.OWNER);
        if (r.displayName() == null || r.displayName().isBlank()) throw ApiException.badRequest("Nome é obrigatório");
        String email = r.email() == null ? "" : r.email().trim().toLowerCase();
        if (!EMAIL.matcher(email).matches()) throw ApiException.badRequest("E-mail inválido");
        if (r.password() == null || r.password().length() < 8) {
            throw ApiException.badRequest("A senha precisa ter pelo menos 8 caracteres");
        }
        String phone = r.phone() == null || r.phone().isBlank() ? null : PhoneNumbers.normalize(r.phone());
        UUID tenantId = TenantContext.require();
        try {
            UserAccount user = users.saveAndFlush(new UserAccount(tenantId, Role.PROFESSIONAL, r.displayName().trim(),
                    email, phone, PasswordHasher.hash(r.password())));
            Professional p = professionals.saveAndFlush(new Professional(tenantId, user.getId(), r.displayName().trim()));
            rotation.enter(p.getId());
            return view(p, user.getEmail());
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("Este e-mail já está cadastrado");
        }
    }

    /**
     * Dono que também atende: vincula um perfil profissional ao próprio usuário,
     * sem segundo e-mail/senha. Idempotente: se já existe, devolve o existente
     * (reativando o perfil, sem mexer no acesso de dono).
     */
    @Transactional
    @CacheEvict(value = "publicInfo", key = "T(com.agenda_api.common.tenant.TenantContext).require().toString()")
    public ProfessionalView createForOwner(String displayName) {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER);
        UserAccount owner = users.findById(me.subjectId())
                .orElseThrow(() -> ApiException.unauthorized("Usuário não encontrado"));
        Optional<Professional> existing = professionals.findByUserId(owner.getId());
        if (existing.isPresent()) {
            Professional p = existing.get();
            if (!p.isActive()) {
                p.setActive(true);
                professionals.saveAndFlush(p);
                rotation.enter(p.getId());
            }
            return view(p, owner.getEmail());
        }
        String name = displayName == null || displayName.isBlank() ? owner.getName() : displayName.trim();
        Professional p = professionals.saveAndFlush(
                new Professional(TenantContext.require(), owner.getId(), name));
        rotation.enter(p.getId());
        return view(p, owner.getEmail());
    }

    /** O dono vê toda a equipe; o profissional vê só a si mesmo. */
    @Transactional(readOnly = true)
    public List<ProfessionalView> list() {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        List<Professional> list = me.role() != Role.PROFESSIONAL
                ? professionals.findAllByOrderByDisplayNameAsc()
                : professionals.findByUserId(me.subjectId()).map(List::of).orElse(List.of());
        return list.stream().map(p -> view(p, null)).toList();
    }

    @Transactional(readOnly = true)
    public ProfessionalView get(UUID id) {
        return view(manageable(id), null);
    }

    @Transactional
    @CacheEvict(value = "publicInfo", key = "T(com.agenda_api.common.tenant.TenantContext).require().toString()")
    public ProfessionalView update(UUID id, UpdateProfessionalRequest r) {
        Professional p = manageable(id);
        if (r.displayName() != null) {
            if (r.displayName().isBlank()) throw ApiException.badRequest("Nome não pode ficar vazio");
            p.setDisplayName(r.displayName().trim());
        }
        if (r.bufferMin() != null) {
            if (r.bufferMin() < 0 || r.bufferMin() > 120) throw ApiException.badRequest("Intervalo deve ficar entre 0 e 120 minutos");
            p.setBufferMin(r.bufferMin());
        }
        if (r.slotStepMin() != null) {
            if (r.slotStepMin() < 5 || r.slotStepMin() > 240) throw ApiException.badRequest("Grade deve ficar entre 5 e 240 minutos");
            p.setSlotStepMin(r.slotStepMin());
        }
        if (r.active() != null) {
            CurrentUser.requireRole(Role.OWNER);
            boolean reactivated = r.active() && !p.isActive();
            p.setActive(r.active());
            if (reactivated) {
                // Volta para a fila do rodízio no nível atual, sem cobrar o período em que esteve fora.
                professionals.saveAndFlush(p);
                rotation.enter(p.getId());
            }
            // Desativar o profissional também revoga o login dele. O dono que também
            // atende mantém o acesso de dono mesmo com o perfil profissional inativo.
            users.findById(p.getUserId())
                    .filter(user -> user.getRole() == Role.PROFESSIONAL)
                    .ifPresent(user -> {
                        user.setActive(r.active());
                        users.saveAndFlush(user);
                    });
        }
        return view(professionals.saveAndFlush(p), null);
    }

    /**
     * Só o dono define a comissão. Vale para os próximos pagamentos confirmados: os já confirmados
     * guardam o percentual da época.
     */
    @Transactional
    public ProfessionalView updateCommission(UUID id, UpdateCommissionRequest r) {
        CurrentUser.requireRole(Role.OWNER);
        Professional p = professionals.findById(id)
                .orElseThrow(() -> ApiException.notFound("Profissional não encontrado"));
        BigDecimal percent = r == null ? null : r.commissionPercent();
        if (percent == null) throw ApiException.badRequest("Informe o percentual de comissão");
        if (percent.signum() < 0 || percent.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw ApiException.badRequest("A comissão deve ficar entre 0 e 100%");
        }
        if (percent.stripTrailingZeros().scale() > 2) {
            throw ApiException.badRequest("A comissão aceita no máximo 2 casas decimais");
        }
        p.setCommissionPercent(percent.setScale(2));
        return view(professionals.saveAndFlush(p), null);
    }

    /** Id do profissional logado, ou null se o usuário atual é o dono. */
    @Transactional(readOnly = true)
    public UUID currentProfessionalId() {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        if (me.role() != Role.PROFESSIONAL) return null;
        return professionals.findByUserId(me.subjectId())
                .orElseThrow(() -> ApiException.forbidden("Profissional não encontrado")).getId();
    }

    // ---------------------------------------------------------------- janelas

    @Transactional(readOnly = true)
    public List<WorkWindowDto> workWindows(UUID professionalId) {
        manageable(professionalId);
        return windows.findByProfessionalId(professionalId).stream()
                .map(w -> new WorkWindowDto(w.getWeekday(), w.getStartMin(), w.getEndMin()))
                .sorted(Comparator.comparingInt(WorkWindowDto::weekday).thenComparingInt(WorkWindowDto::startMin)).toList();
    }

    @Transactional
    public List<WorkWindowDto> replaceWorkWindows(UUID professionalId, List<WorkWindowDto> items) {
        manageable(professionalId);
        for (WorkWindowDto w : items) {
            if (w.weekday() < 0 || w.weekday() > 6 || w.startMin() < 0 || w.endMin() > 1440 || w.endMin() <= w.startMin()) {
                throw ApiException.badRequest("Janela de trabalho inválida");
            }
        }
        List<WorkWindowDto> sorted = items.stream()
                .sorted(Comparator.comparingInt(WorkWindowDto::weekday).thenComparingInt(WorkWindowDto::startMin)).toList();
        for (int i = 1; i < sorted.size(); i++) {
            WorkWindowDto a = sorted.get(i - 1);
            WorkWindowDto b = sorted.get(i);
            if (a.weekday() == b.weekday() && b.startMin() < a.endMin()) {
                throw ApiException.badRequest("Há janelas de trabalho sobrepostas no mesmo dia");
            }
        }
        windows.deleteByProfessionalId(professionalId);
        windows.flush();
        UUID tenantId = TenantContext.require();
        windows.saveAll(sorted.stream()
                .map(w -> new WorkWindowEntity(tenantId, professionalId, w.weekday(), w.startMin(), w.endMin())).toList());
        windows.flush();
        return sorted;
    }

    // ------------------------------------------------------- folgas e feriados

    @Transactional(readOnly = true)
    public List<ExceptionView> exceptions(UUID professionalId, LocalDate from, LocalDate to) {
        manageable(professionalId);
        return exceptions.findByProfessionalIdAndDayBetweenOrderByDayAsc(professionalId, from, to).stream()
                .map(e -> new ExceptionView(e.getId(), e.getDay(), e.getKind(), e.getStartMin(), e.getEndMin())).toList();
    }

    @Transactional
    public ExceptionView addException(UUID professionalId, ExceptionRequest r) {
        manageable(professionalId);
        if (r.day() == null || r.kind() == null) throw ApiException.badRequest("Informe o dia e o tipo");
        if ((r.startMin() == null) != (r.endMin() == null)) {
            throw ApiException.badRequest("Informe início e fim, ou nenhum dos dois");
        }
        if (r.startMin() != null && (r.startMin() < 0 || r.endMin() > 1440 || r.endMin() <= r.startMin())) {
            throw ApiException.badRequest("Horário inválido");
        }
        if (r.kind() == ExceptionKind.OFF) {
            ZoneId zone = ZoneId.of(tenants.current().getTimezone());
            Instant from = r.day().atStartOfDay(zone).plusMinutes(r.startMin() == null ? 0 : r.startMin()).toInstant();
            Instant to = r.day().atStartOfDay(zone).plusMinutes(r.endMin() == null ? 1440 : r.endMin()).toInstant();
            long booked = appointments.countOverlapping(professionalId,
                    List.of(AppointmentStatus.HOLD, AppointmentStatus.CONFIRMED), from, to);
            if (booked > 0) {
                throw ApiException.conflict("Há agendamentos neste período. Cancele ou remarque antes de marcar a folga");
            }
        }
        ScheduleExceptionEntity saved = exceptions.saveAndFlush(new ScheduleExceptionEntity(TenantContext.require(),
                professionalId, r.day(), r.kind(), r.startMin(), r.endMin()));
        return new ExceptionView(saved.getId(), saved.getDay(), saved.getKind(), saved.getStartMin(), saved.getEndMin());
    }

    @Transactional
    public void deleteException(UUID professionalId, UUID exceptionId) {
        manageable(professionalId);
        ScheduleExceptionEntity e = exceptions.findById(exceptionId)
                .filter(x -> x.getProfessionalId().equals(professionalId))
                .orElseThrow(() -> ApiException.notFound("Folga não encontrada"));
        exceptions.delete(e);
    }

    // --------------------------------------------------- serviços do profissional

    @Transactional(readOnly = true)
    public List<OfferDto> offers(UUID professionalId) {
        manageable(professionalId);
        return offers.findByProfessionalId(professionalId).stream()
                .map(o -> new OfferDto(o.getServiceId(), o.getDurationMin(), o.getPriceCents(), o.isActive())).toList();
    }

    @Transactional
    @CacheEvict(value = "publicInfo", key = "T(com.agenda_api.common.tenant.TenantContext).require().toString()")
    public List<OfferDto> replaceOffers(UUID professionalId, List<OfferDto> items) {
        manageable(professionalId);
        Set<UUID> seen = new HashSet<>();
        for (OfferDto o : items) {
            if (o.durationMin() < 5 || o.durationMin() > 600) throw ApiException.badRequest("Duração deve ficar entre 5 e 600 minutos");
            if (o.priceCents() < 0) throw ApiException.badRequest("Preço não pode ser negativo");
            if (!seen.add(o.serviceId())) throw ApiException.badRequest("Serviço repetido na lista");
            catalog.require(o.serviceId());
        }
        offers.deleteByProfessionalId(professionalId);
        offers.flush();
        UUID tenantId = TenantContext.require();
        offers.saveAll(items.stream().map(o -> new ServiceOffer(tenantId, professionalId, o.serviceId(),
                o.durationMin(), o.priceCents(), o.active())).toList());
        offers.flush();
        return items;
    }

    // ------------------------------------------------------- fonte da agenda

    @Transactional(readOnly = true)
    public AgendaSourceService.AgendaSourceView agendaSource(UUID professionalId) {
        manageable(professionalId);
        return agendaSources.view(professionalId);
    }

    /** Declara que o profissional usa somente a agenda interna. Fica registrado quem declarou e quando. */
    @Transactional
    @CacheEvict(value = "publicInfo", key = "T(com.agenda_api.common.tenant.TenantContext).require().toString()")
    public AgendaSourceService.AgendaSourceView declareInternalAgenda(UUID professionalId) {
        manageable(professionalId);
        agendaSources.declareInternal(professionalId, CurrentUser.require().subjectId());
        return agendaSources.view(professionalId);
    }

    @Transactional
    @CacheEvict(value = "publicInfo", key = "T(com.agenda_api.common.tenant.TenantContext).require().toString()")
    public AgendaSourceService.AgendaSourceView revokeInternalAgenda(UUID professionalId) {
        manageable(professionalId);
        agendaSources.revokeInternal(professionalId, CurrentUser.require().subjectId());
        return agendaSources.view(professionalId);
    }

    // ------------------------------------------------------------------ apoio

    /** Dono: qualquer profissional. Profissional: só o próprio registro. */
    private Professional manageable(UUID professionalId) {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        Professional p = professionals.findById(professionalId)
                .orElseThrow(() -> ApiException.notFound("Profissional não encontrado"));
        if (me.role() == Role.PROFESSIONAL && !p.getUserId().equals(me.subjectId())) {
            throw ApiException.forbidden("Você só pode alterar a sua própria agenda");
        }
        return p;
    }

    private ProfessionalView view(Professional p, String email) {
        String mail = email != null ? email : users.findById(p.getUserId()).map(UserAccount::getEmail).orElse(null);
        return new ProfessionalView(p.getId(), p.getUserId(), p.getDisplayName(), mail, p.getBufferMin(),
                p.getSlotStepMin(), p.isActive(), p.getCommissionPercent(), agendaSources.view(p.getId()).source());
    }
}
