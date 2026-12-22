package com.agenda_api.catalog;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ComboItemRepository extends JpaRepository<ComboItem, ComboItemId> {

    List<ComboItem> findByComboId(UUID comboId);

    List<ComboItem> findByComboIdIn(Collection<UUID> comboIds);

    void deleteByComboId(UUID comboId);
}
