package com.agenda_api.catalog;

import java.util.List;
import java.util.UUID;

public final class CatalogDtos {

    private CatalogDtos() {}

    public record ComboPart(UUID serviceId, String name) {}

    public record CatalogItemView(UUID id, String name, ItemKind kind, boolean active, List<ComboPart> parts) {}

    public record CreateServiceRequest(String name) {}

    public record CreateComboRequest(String name, List<UUID> serviceIds) {}

    /** Campos nulos não são alterados. serviceIds só vale para combos. */
    public record UpdateItemRequest(String name, Boolean active, List<UUID> serviceIds) {}
}
