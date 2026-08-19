package com.madp.domain.production.domain.vo;

import com.madp.domain.production.domain.entity.ProductionPlanStatus;

import java.time.LocalDate;

/**
 * 생산계획 동적 조회 조건. null인 항목은 조건에서 빠진다.
 *
 * @param from 계획일 시작 (포함)
 * @param to   계획일 종료 (포함)
 */
public record ProductionPlanSearchCondition(
        Long plantId,
        Long lineId,
        LocalDate from,
        LocalDate to,
        ProductionPlanStatus status) {

    public static ProductionPlanSearchCondition empty() {
        return new ProductionPlanSearchCondition(null, null, null, null, null);
    }
}
