package com.madp.domain.scm.domain.vo;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Pegging 그래프의 노드.
 *
 * <p><b>날짜가 식별자의 일부다.</b> 같은 품목이라도 9/10 소요와 9/20 소요는 별개의 소요이며,
 * 발주도 따로 나간다. 품목 ID만으로 묶으면 서로 다른 시점의 소요가 뒤엉켜 역추적이 무의미해진다.
 *
 * @param type        노드 종류
 * @param referenceId DEMAND면 productionPlanId, ITEM이면 itemId
 * @param requireDate 소요일 (Plant 로컬 날짜)
 */
public record PeggingNode(PeggingSourceType type, long referenceId, LocalDate requireDate) {

    public PeggingNode {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(requireDate, "requireDate must not be null");
        if (referenceId <= 0) {
            throw new IllegalArgumentException("referenceId must be positive: " + referenceId);
        }
    }

    /** 최상위 수요 노드 — 확정 생산계획. */
    public static PeggingNode demand(long productionPlanId, LocalDate planDate) {
        return new PeggingNode(PeggingSourceType.DEMAND, productionPlanId, planDate);
    }

    /** 중간 품목 소요 노드. */
    public static PeggingNode item(long itemId, LocalDate requireDate) {
        return new PeggingNode(PeggingSourceType.ITEM, itemId, requireDate);
    }

    public boolean isDemandRoot() {
        return type == PeggingSourceType.DEMAND;
    }

    /**
     * @throws IllegalStateException DEMAND 노드에서 호출한 경우
     */
    public long itemId() {
        if (type != PeggingSourceType.ITEM) {
            throw new IllegalStateException("not an item node: " + this);
        }
        return referenceId;
    }
}
