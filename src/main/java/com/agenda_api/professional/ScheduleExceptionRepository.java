package com.agenda_api.professional;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ScheduleExceptionRepository extends JpaRepository<ScheduleExceptionEntity, UUID> {

    List<ScheduleExceptionEntity> findByProfessionalIdAndDayBetweenOrderByDayAsc(UUID professionalId, LocalDate from,
                                                                                LocalDate to);

    List<ScheduleExceptionEntity> findByProfessionalIdInAndDayBetween(Collection<UUID> professionalIds,
                                                                      LocalDate from, LocalDate to);
}
