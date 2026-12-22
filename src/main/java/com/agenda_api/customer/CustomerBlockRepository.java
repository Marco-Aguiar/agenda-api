package com.agenda_api.customer;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CustomerBlockRepository extends JpaRepository<CustomerBlock, UUID> {

    Optional<CustomerBlock> findByCustomerIdAndUnblockedAtIsNull(UUID customerId);

    List<CustomerBlock> findByCustomerIdInAndUnblockedAtIsNull(Collection<UUID> customerIds);
}
