package com.agenda_api.professional;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ServiceOfferRepository extends JpaRepository<ServiceOffer, ServiceOfferId> {

    List<ServiceOffer> findByProfessionalId(UUID professionalId);

    List<ServiceOffer> findByServiceIdAndActiveTrue(UUID serviceId);

    Optional<ServiceOffer> findByProfessionalIdAndServiceId(UUID professionalId, UUID serviceId);

    void deleteByProfessionalId(UUID professionalId);
}
