package com.agenda_api.professional;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProfessionalRepository extends JpaRepository<Professional, UUID> {

    Optional<Professional> findByUserId(UUID userId);

    List<Professional> findAllByOrderByDisplayNameAsc();

    List<Professional> findByActiveTrueOrderByDisplayNameAsc();
}
