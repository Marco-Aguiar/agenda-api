package com.agenda_api.legal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface TermsAcceptanceRepository extends JpaRepository<TermsAcceptance, UUID> {

    Optional<TermsAcceptance> findByUserIdAndTermsVersionAndPrivacyVersion(UUID userId, String termsVersion,
                                                                           String privacyVersion);
}
