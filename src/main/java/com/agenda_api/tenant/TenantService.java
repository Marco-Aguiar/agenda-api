package com.agenda_api.tenant;

import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.notification.NotificationChannel;
import com.agenda_api.notification.ReminderRule;
import com.agenda_api.notification.ReminderRuleRepository;
import com.agenda_api.tenant.TenantDtos.BusinessHourDto;
import com.agenda_api.tenant.TenantDtos.ReminderRuleDto;
import com.agenda_api.tenant.TenantDtos.TenantResponse;
import com.agenda_api.tenant.TenantDtos.UpdateTenantRequest;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.regex.Pattern;

@Service
public class TenantService {

    private static final Pattern COLOR = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    private final TenantRepository tenants;
    private final BusinessHourRepository hours;
    private final ReminderRuleRepository reminderRules;

    public TenantService(TenantRepository tenants, BusinessHourRepository hours,
                         ReminderRuleRepository reminderRules) {
        this.tenants = tenants;
        this.hours = hours;
        this.reminderRules = reminderRules;
    }

    /** Estabelecimento da requisição atual. */
    @Transactional(readOnly = true)
    public Tenant current() {
        return tenants.findById(TenantContext.require())
                .orElseThrow(() -> ApiException.notFound("Estabelecimento não encontrado"));
    }

    @Transactional(readOnly = true)
    public TenantResponse get() {
        return TenantResponse.from(current());
    }

    @CacheEvict(value = "publicInfo", key = "T(com.agenda_api.common.tenant.TenantContext).require().toString()")
    @Transactional
    public TenantResponse update(UpdateTenantRequest r) {
        CurrentUser.requireRole(Role.OWNER);
        Tenant t = current();
        if (r.name() != null) {
            if (r.name().isBlank()) throw ApiException.badRequest("Nome não pode ficar vazio");
            t.setName(r.name().trim());
        }
        if (r.logoUrl() != null) t.setLogoUrl(blankToNull(r.logoUrl()));
        if (r.primaryColor() != null) t.setPrimaryColor(color(r.primaryColor()));
        if (r.secondaryColor() != null) t.setSecondaryColor(color(r.secondaryColor()));
        if (r.address() != null) t.setAddress(blankToNull(r.address()));
        if (r.phone() != null) t.setPhone(blankToNull(r.phone()));
        if (r.whatsappPhoneId() != null) t.setWhatsappPhoneId(blankToNull(r.whatsappPhoneId()));
        if (r.minCancelNoticeMin() != null) {
            if (r.minCancelNoticeMin() < 0) throw ApiException.badRequest("Antecedência mínima não pode ser negativa");
            t.setMinCancelNoticeMin(r.minCancelNoticeMin());
        }
        if (r.autoCompleteHours() != null) {
            if (r.autoCompleteHours() < 1) throw ApiException.badRequest("Conclusão automática precisa ser de pelo menos 1 hora");
            t.setAutoCompleteHours(r.autoCompleteHours());
        }
        return TenantResponse.from(tenants.saveAndFlush(t));
    }

    @Transactional(readOnly = true)
    public List<BusinessHourDto> businessHours() {
        return hours.findAllByOrderByWeekdayAscOpenMinAsc().stream()
                .map(h -> new BusinessHourDto(h.getWeekday(), h.getOpenMin(), h.getCloseMin())).toList();
    }

    @CacheEvict(value = "publicInfo", key = "T(com.agenda_api.common.tenant.TenantContext).require().toString()")
    @Transactional
    public List<BusinessHourDto> replaceBusinessHours(List<BusinessHourDto> items) {
        CurrentUser.requireRole(Role.OWNER);
        for (BusinessHourDto h : items) {
            if (h.weekday() < 0 || h.weekday() > 6 || h.openMin() < 0 || h.closeMin() > 1440
                    || h.closeMin() <= h.openMin()) {
                throw ApiException.badRequest("Horário de funcionamento inválido");
            }
        }
        hours.deleteAll();
        hours.flush();
        var tenantId = TenantContext.require();
        hours.saveAll(items.stream().map(h -> new BusinessHour(tenantId, h.weekday(), h.openMin(), h.closeMin())).toList());
        hours.flush();
        return businessHours();
    }

    @Transactional(readOnly = true)
    public List<ReminderRuleDto> reminderRules() {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER, Role.PROFESSIONAL);
        return reminderRules.findAll().stream()
                .map(r -> new ReminderRuleDto(r.getMinutesBefore(), r.getChannel()))
                .sorted(java.util.Comparator.comparingInt(ReminderRuleDto::minutesBefore))
                .toList();
    }

    @Transactional
    public List<ReminderRuleDto> replaceReminderRules(List<ReminderRuleDto> items) {
        CurrentUser.requireRole(Role.OWNER);
        for (ReminderRuleDto r : items) {
            if (r.minutesBefore() <= 0) throw ApiException.badRequest("minutesBefore deve ser maior que zero");
            if (r.channel() == NotificationChannel.PANEL)
                throw ApiException.badRequest("Canal PANEL não é válido para lembretes");
        }
        reminderRules.deleteAll();
        reminderRules.flush();
        var tenantId = TenantContext.require();
        reminderRules.saveAll(items.stream()
                .map(r -> new ReminderRule(tenantId, r.minutesBefore(), r.channel()))
                .toList());
        reminderRules.flush();
        return reminderRules();
    }

    private static String color(String value) {
        if (value.isBlank()) return null;
        if (!COLOR.matcher(value).matches()) throw ApiException.badRequest("Cor inválida. Use o formato #RRGGBB");
        return value;
    }

    private static String blankToNull(String value) {
        return value.isBlank() ? null : value.trim();
    }
}
