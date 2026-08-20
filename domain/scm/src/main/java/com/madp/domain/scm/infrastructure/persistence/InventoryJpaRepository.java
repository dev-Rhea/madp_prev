package com.madp.domain.scm.infrastructure.persistence;

import com.madp.domain.scm.domain.entity.Inventory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface InventoryJpaRepository
        extends JpaRepository<Inventory, Inventory.InventoryKey> {

    List<Inventory> findAllByIdItemId(Long itemId);
}
