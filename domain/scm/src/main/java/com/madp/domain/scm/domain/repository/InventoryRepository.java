package com.madp.domain.scm.domain.repository;

import com.madp.domain.scm.domain.entity.Inventory;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface InventoryRepository {

    Inventory save(Inventory inventory);

    Optional<Inventory> find(Long itemId, Long warehouseId);

    /** 품목의 전 창고 재고. MRP는 창고를 가리지 않고 합산한다. */
    List<Inventory> findByItemId(Long itemId);

    /**
     * 품목별 가용 재고 합계를 <b>한 번에</b> 가져온다.
     *
     * <p>MRP가 품목마다 {@link #findByItemId}를 부르면 10만 품목에 10만 번이다. 그 비용은
     * 계산 자체를 압도한다 — 실제로 그렇게 짜여 있었고 이 메서드가 그것을 대체한다.
     *
     * <p>합산과 차감을 <b>DB에서</b> 한다. 엔티티를 전부 실어 와 자바에서 접으면 행 수만큼
     * 객체가 만들어지고, 그것도 10만 품목 규모에서는 무시할 수 없다.
     *
     * @return 품목 ID → {@code SUM(on_hand − allocated)}. 재고가 없는 품목은 키가 없다
     */
    Map<Long, BigDecimal> sumAvailableByItem();

    List<Inventory> search(Long warehouseId, Long itemId, long offset, int limit);

    long countBy(Long warehouseId, Long itemId);
}
