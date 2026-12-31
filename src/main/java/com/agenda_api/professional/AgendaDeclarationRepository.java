package com.agenda_api.professional;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgendaDeclarationRepository extends JpaRepository<AgendaDeclaration, UUID> {

    Optional<AgendaDeclaration> findByProfessionalIdAndRevokedAtIsNull(UUID professionalId);

    List<AgendaDeclaration> findByRevokedAtIsNull();
}
