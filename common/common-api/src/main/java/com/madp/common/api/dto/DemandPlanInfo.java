package com.madp.common.api.dto;

import java.math.BigDecimal;

/**
 * 도메인 간에 오가는 수요계획 정보.
 *
 * <p>production이 MPS를 세울 때 근거가 되는 값이다. 확정된 수요만 계획 대상이므로
 * {@code confirmed} 여부가 함께 온다 (ERR_PP_013 판정).
 *
 * @param consumedQty 확정 수요가 소진한 예측량. Forecast Consumption의 입력
 */
public record DemandPlanInfo(
        long demandPlanId,
        long salesChannelId,
        long itemId,
        Long variantId,
        String yearMonth,
        BigDecimal targetQty,
        BigDecimal consumedQty,
        boolean confirmed) {

    /** 아직 소진되지 않은 예측량. */
    public BigDecimal unconsumedForecast() {
        BigDecimal remaining = targetQty.subtract(consumedQty);
        return remaining.signum() < 0 ? BigDecimal.ZERO : remaining;
    }
}
