package com.agenda_api.catalog;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CatalogItemRepository extends JpaRepository<CatalogItem, UUID> {

    List<CatalogItem> findAllByOrderByNameAsc();

    List<CatalogItem> findByActiveTrueOrderByNameAsc();
}
