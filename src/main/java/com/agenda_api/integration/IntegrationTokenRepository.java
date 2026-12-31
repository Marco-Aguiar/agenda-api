package com.agenda_api.integration;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IntegrationTokenRepository extends JpaRepository<IntegrationToken, UUID> {

    Optional<IntegrationToken> findByProfessionalIdAndProvider(UUID professionalId, String provider);

    List<IntegrationToken> findByProvider(String provider);

    void deleteByProfessionalIdAndProvider(UUID professionalId, String provider);
}
