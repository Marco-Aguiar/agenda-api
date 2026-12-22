package com.agenda_api.professional;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface WorkWindowRepository extends JpaRepository<WorkWindowEntity, UUID> {

    List<WorkWindowEntity> findByProfessionalId(UUID professionalId);

    List<WorkWindowEntity> findByProfessionalIdIn(Collection<UUID> professionalIds);

    void deleteByProfessionalId(UUID professionalId);
}
