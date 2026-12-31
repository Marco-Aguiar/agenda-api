package com.agenda_api.reactivation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ReactivationContactRepository extends JpaRepository<ReactivationContact, UUID> {

    List<ReactivationContact> findByCustomerIdOrderByContactedAtDesc(UUID customerId);
}
