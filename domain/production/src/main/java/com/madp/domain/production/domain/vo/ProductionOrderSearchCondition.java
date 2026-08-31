package com.madp.domain.production.domain.vo;

import com.madp.domain.production.domain.entity.ProductionOrderStatus;

import java.time.LocalDate;
import java.util.Objects;

/**
 * 생산순서 목록 조회 조건. API 명세서 3.3.
 *
 * <p><b>{@code planDate}는 필수다.</b> 생산순서는 라인·일자 단위의 작업 큐이고,
 * 날짜 없이 조회하면 순번이 의미를 잃는다 — 서로 다른 날의 1000번이 뒤섞인다.
 * 인덱스도 {@code (line_id, plan_date, sequence_no)}라 날짜가 없으면 타지 못한다.
 */
public record ProductionOrderSearchCondition(
        Long plantId,
        Long lineId,
        LocalDate planDate,
        ProductionOrderStatus status) {

    public ProductionOrderSearchCondition {
        Objects.requireNonNull(planDate, "planDate must not be null");
        if (plantId == null && lineId == null) {
            throw new IllegalArgumentException("either plantId or lineId is required");
        }
    }

    /** 캐시 키의 일부. 라인이 지정되지 않으면 공장 전체다. */
    public String cacheKey() {
        return (lineId != null ? "line:" + lineId : "plant:" + plantId)
                + ":" + planDate
                + (status != null ? ":" + status : "");
    }
}
