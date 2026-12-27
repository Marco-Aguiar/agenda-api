package com.agenda_api.auth;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface UserRepository extends JpaRepository<UserAccount, UUID> {

    List<UserAccount> findByRoleAndActiveTrue(Role role);

    List<UserAccount> findByRoleOrderByNameAsc(Role role);
}
