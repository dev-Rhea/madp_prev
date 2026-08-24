package com.madp.common.api.dto;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * BOM 구성 한 줄 — 소요량과 스크랩률까지.
 *
 * <p>{@link BomEdge}는 LLC 계산용이라 ID만 있으면 되지만, MRP 전개는 수량을 곱해야 한다.
 * 50만 건을 다루므로 필요 없는 필드를 싣지 않으려고 둘을 나눴다.
 *
 * @param scrapRate 스크랩률. null이면 0으로 본다
 */
public record BomComponent(
        long parentItemId,
        long childItemId,
        BigDecimal qtyPerUnit,
        BigDecimal scrapRate) {

    public BomComponent {
        Objects.requireNonNull(qtyPerUnit, "qtyPerUnit must not be null");
        scrapRate = scrapRate == null ? BigDecimal.ZERO : scrapRate;
    }

    public BomEdge toEdge() {
        return new BomEdge(parentItemId, childItemId);
    }
}
