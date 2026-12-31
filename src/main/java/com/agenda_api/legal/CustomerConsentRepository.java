package com.agenda_api.legal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CustomerConsentRepository extends JpaRepository<CustomerConsent, UUID> {

    Optional<CustomerConsent> findByCustomerIdAndTypeAndRevokedAtIsNull(UUID customerId, ConsentType type);

    List<CustomerConsent> findByCustomerIdAndRevokedAtIsNull(UUID customerId);

    List<CustomerConsent> findByCustomerIdOrderByGrantedAtDesc(UUID customerId);
}
