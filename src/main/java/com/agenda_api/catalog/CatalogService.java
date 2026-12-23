package com.agenda_api.catalog;

import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.catalog.CatalogDtos.CatalogItemView;
import com.agenda_api.catalog.CatalogDtos.ComboPart;
import com.agenda_api.catalog.CatalogDtos.CreateComboRequest;
import com.agenda_api.catalog.CatalogDtos.CreateServiceRequest;
import com.agenda_api.catalog.CatalogDtos.UpdateItemRequest;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class CatalogService {

    private final CatalogItemRepository items;
    private final ComboItemRepository comboItems;

    public CatalogService(CatalogItemRepository items, ComboItemRepository comboItems) {
        this.items = items;
        this.comboItems = comboItems;
    }

    @Transactional(readOnly = true)
    public List<CatalogItemView> list(boolean onlyActive) {
        List<CatalogItem> all = onlyActive ? items.findByActiveTrueOrderByNameAsc() : items.findAllByOrderByNameAsc();
        return toViews(all);
    }

    @Transactional(readOnly = true)
    public CatalogItem require(UUID id) {
        return items.findById(id).orElseThrow(() -> ApiException.notFound("Serviço não encontrado"));
    }

    @Transactional(readOnly = true)
    public CatalogItem requireActive(UUID id) {
        CatalogItem item = require(id);
        if (!item.isActive()) throw ApiException.conflict("Este serviço não está mais disponível");
        return item;
    }

    @Transactional
    @CacheEvict(value = "publicInfo", key = "T(com.agenda_api.common.tenant.TenantContext).require().toString()")
    public CatalogItemView createService(CreateServiceRequest r) {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER);
        CatalogItem item = saveNew(new CatalogItem(TenantContext.require(), name(r.name()), ItemKind.SERVICE));
        return toViews(List.of(item)).get(0);
    }

    @Transactional
    @CacheEvict(value = "publicInfo", key = "T(com.agenda_api.common.tenant.TenantContext).require().toString()")
    public CatalogItemView createCombo(CreateComboRequest r) {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER);
        CatalogItem combo = saveNew(new CatalogItem(TenantContext.require(), name(r.name()), ItemKind.COMBO));
        replaceParts(combo.getId(), r.serviceIds());
        return toViews(List.of(combo)).get(0);
    }

    @Transactional
    @CacheEvict(value = "publicInfo", key = "T(com.agenda_api.common.tenant.TenantContext).require().toString()")
    public CatalogItemView update(UUID id, UpdateItemRequest r) {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER);
        CatalogItem item = require(id);
        if (r.name() != null) item.setName(name(r.name()));
        if (r.active() != null) item.setActive(r.active());
        if (r.serviceIds() != null) {
            if (item.getKind() != ItemKind.COMBO) throw ApiException.badRequest("Só combos têm lista de serviços");
            replaceParts(id, r.serviceIds());
        }
        try {
            items.saveAndFlush(item);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("Já existe um serviço com este nome");
        }
        return toViews(List.of(item)).get(0);
    }

    private CatalogItem saveNew(CatalogItem item) {
        try {
            return items.saveAndFlush(item);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("Já existe um serviço com este nome");
        }
    }

    private void replaceParts(UUID comboId, List<UUID> serviceIds) {
        if (serviceIds == null || serviceIds.size() < 2) {
            throw ApiException.badRequest("Um combo precisa de pelo menos 2 serviços");
        }
        Set<UUID> unique = new HashSet<>(serviceIds);
        List<CatalogItem> found = items.findAllById(unique);
        if (found.size() != unique.size() || found.stream().anyMatch(i -> i.getKind() != ItemKind.SERVICE)) {
            throw ApiException.badRequest("Informe apenas serviços válidos (não combos) na composição");
        }
        comboItems.deleteByComboId(comboId);
        comboItems.flush();
        UUID tenantId = TenantContext.require();
        comboItems.saveAll(unique.stream().map(sid -> new ComboItem(tenantId, comboId, sid)).toList());
        comboItems.flush();
    }

    private List<CatalogItemView> toViews(List<CatalogItem> list) {
        List<UUID> comboIds = list.stream().filter(i -> i.getKind() == ItemKind.COMBO).map(CatalogItem::getId).toList();
        Map<UUID, List<ComboItem>> parts = comboIds.isEmpty() ? Map.of()
                : comboItems.findByComboIdIn(comboIds).stream().collect(Collectors.groupingBy(ComboItem::getComboId));
        Map<UUID, CatalogItem> byId = items.findAll().stream().collect(Collectors.toMap(CatalogItem::getId, Function.identity()));
        return list.stream().map(i -> new CatalogItemView(i.getId(), i.getName(), i.getKind(), i.isActive(),
                parts.getOrDefault(i.getId(), List.of()).stream()
                        .map(p -> new ComboPart(p.getServiceId(), byId.get(p.getServiceId()).getName())).toList())).toList();
    }

    private static String name(String value) {
        if (value == null || value.isBlank()) throw ApiException.badRequest("Nome é obrigatório");
        return value.trim();
    }
}
