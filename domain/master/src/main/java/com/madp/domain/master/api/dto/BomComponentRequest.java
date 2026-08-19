package com.madp.domain.master.api.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * BOM 구성품 한 줄.
 *
 * @param scrapRate null이면 0. 범위 검증([0,1))은 엔티티가 ERR_SC_024로 한다
 */
public record BomComponentRequest(
        @NotNull Long childItemId,
        @NotNull @Positive BigDecimal qtyPerUnit,
        BigDecimal scrapRate,
        @Size(max = 10) String unit,
        int seq) {
}
