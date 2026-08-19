package com.madp.domain.demand.domain.vo;

import com.madp.domain.demand.domain.entity.DemandPlanStatus;

import java.time.YearMonth;

/**
 * 수요계획 동적 조회 조건. null인 항목은 조건에서 빠진다.
 */
public record DemandPlanSearchCondition(
        Long salesChannelId,
        Long itemId,
        YearMonth yearMonth,
        DemandPlanStatus status) {

    public static DemandPlanSearchCondition empty() {
        return new DemandPlanSearchCondition(null, null, null, null);
    }
}
