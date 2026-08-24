package com.madp.common.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 도메인 간에 오가는 생산계획 정보. <b>MRP의 최상위 수요</b>다.
 *
 * @param planDate    생산 예정일. MRP의 소요일 기준이 된다
 * @param plannedQty  계획 수량
 */
public record ProductionPlanInfo(
        long productionPlanId,
        long plantId,
        Long lineId,
        long itemId,
        Long variantId,
        LocalDate planDate,
        BigDecimal plannedQty,
        boolean confirmed) {
}
