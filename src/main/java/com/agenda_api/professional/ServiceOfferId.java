package com.agenda_api.professional;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

public class ServiceOfferId implements Serializable {

    private UUID professionalId;
    private UUID serviceId;

    public ServiceOfferId() {}

    public ServiceOfferId(UUID professionalId, UUID serviceId) {
        this.professionalId = professionalId;
        this.serviceId = serviceId;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ServiceOfferId other
                && Objects.equals(professionalId, other.professionalId) && Objects.equals(serviceId, other.serviceId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(professionalId, serviceId);
    }
}
