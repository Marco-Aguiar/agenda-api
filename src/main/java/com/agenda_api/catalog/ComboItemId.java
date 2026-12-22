package com.agenda_api.catalog;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

public class ComboItemId implements Serializable {

    private UUID comboId;
    private UUID serviceId;

    public ComboItemId() {}

    public ComboItemId(UUID comboId, UUID serviceId) {
        this.comboId = comboId;
        this.serviceId = serviceId;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ComboItemId other
                && Objects.equals(comboId, other.comboId) && Objects.equals(serviceId, other.serviceId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(comboId, serviceId);
    }
}
