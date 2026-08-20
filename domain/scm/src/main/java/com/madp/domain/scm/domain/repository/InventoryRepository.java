package com.madp.domain.scm.domain.repository;

import com.madp.domain.scm.domain.entity.Inventory;

import java.util.List;
import java.util.Optional;

public interface InventoryRepository {

    Inventory save(Inventory inventory);

    Optional<Inventory> find(Long itemId, Long warehouseId);

    /** 품목의 전 창고 재고. MRP는 창고를 가리지 않고 합산한다. */
    List<Inventory> findByItemId(Long itemId);

    List<Inventory> search(Long warehouseId, Long itemId, long offset, int limit);

    long countBy(Long warehouseId, Long itemId);
}
