package com.agenda_api.catalog;

import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public final class CatalogDtos {

    private CatalogDtos() {}

    public record ComboPart(UUID serviceId, String name) {}

    public record CatalogItemView(UUID id, String name, ItemKind kind, boolean active, List<ComboPart> parts) {}

    public record CreateServiceRequest(@Size(max = 120) String name) {}

    public record CreateComboRequest(@Size(max = 120) String name, @Size(max = 100) List<UUID> serviceIds) {}

    /** Campos nulos não são alterados. serviceIds só vale para combos. */
    public record UpdateItemRequest(@Size(max = 120) String name, Boolean active, @Size(max = 100) List<UUID> serviceIds) {}
}
