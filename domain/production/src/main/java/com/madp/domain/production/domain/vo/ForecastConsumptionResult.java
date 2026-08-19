package com.madp.domain.production.domain.vo;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Forecast Consumption 결과.
 *
 * <p>총수요 숫자 하나만 돌려주면 "예측이 얼마나 남았는지"가 사라진다. 계획자는 예측이
 * 아직 2,000대 남았는지 전부 소진됐는지를 보고 판단하므로, 구성 요소를 함께 노출한다.
 *
 * @param forecastQty        원래 예측 수량
 * @param consumedQty        확정 수요가 소진한 예측량
 * @param unconsumedForecast 아직 남은 예측량
 * @param confirmedOrderQty  확정 수요
 * @param grossDemand        총수요 = 미소진 예측 + 확정 수요
 */
public record ForecastConsumptionResult(
        BigDecimal forecastQty,
        BigDecimal consumedQty,
        BigDecimal unconsumedForecast,
        BigDecimal confirmedOrderQty,
        BigDecimal grossDemand) {

    public ForecastConsumptionResult {
        Objects.requireNonNull(forecastQty, "forecastQty must not be null");
        Objects.requireNonNull(consumedQty, "consumedQty must not be null");
        Objects.requireNonNull(unconsumedForecast, "unconsumedForecast must not be null");
        Objects.requireNonNull(confirmedOrderQty, "confirmedOrderQty must not be null");
        Objects.requireNonNull(grossDemand, "grossDemand must not be null");
    }

    /** 확정 수요가 예측을 전부 먹었는지. 예측이 과소 산정됐다는 신호다. */
    public boolean isFullyConsumed() {
        return unconsumedForecast.signum() == 0 && forecastQty.signum() > 0;
    }

    /** 확정 수요가 예측을 넘어선 초과분. 넘지 않았으면 0. */
    public BigDecimal overrun() {
        BigDecimal excess = confirmedOrderQty.subtract(forecastQty);
        return excess.signum() > 0 ? excess : BigDecimal.ZERO;
    }
}
