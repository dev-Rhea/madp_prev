package com.madp.domain.production.domain.service;

import com.madp.domain.production.domain.vo.ForecastConsumptionResult;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Forecast Consumption — 확정 수요가 예측을 소진하는 규칙. 「날짜·수량 계산 규칙」 9장.
 *
 * <pre>
 *   gross_demand = max(forecast_qty − consumed_qty, 0) + confirmed_order_qty
 * </pre>
 *
 * <p><b>이중 계상을 막는 것이 목적이다.</b> 예측 5,000대를 세워둔 상태에서 확정 주문
 * 3,000대가 들어오면, 그 3,000대는 이미 예측에 포함되어 있던 물량이다. 그냥 더하면
 * 8,000대를 만들게 된다. 확정된 만큼 예측을 깎고 나서 더해야 5,000대가 나온다.
 *
 * <table border="1">
 *   <caption>규칙 문서 9장 예시</caption>
 *   <tr><th>예측</th><th>확정</th><th>총수요</th></tr>
 *   <tr><td>5000</td><td>3000</td><td>2000 + 3000 = 5000</td></tr>
 *   <tr><td>5000</td><td>6000</td><td>0 + 6000 = 6000</td></tr>
 *   <tr><td>5000</td><td>0</td><td>5000 + 0 = 5000</td></tr>
 * </table>
 *
 * <p><b>소진 범위는 동일 (item, variant, yearMonth) 안에서만이다.</b>
 * ({@code consumption-scope: SAME_PERIOD}) 전월·차월 이월 소진은 8월 범위 밖이라,
 * 이 계산기는 기간을 인자로 받지 않는다 — 호출자가 같은 버킷끼리 짝지어 넘긴다.
 *
 * <p>반올림하지 않는다. 뺄셈과 덧셈뿐이라 정밀도 손실이 생길 여지가 없다.
 */
public final class ForecastConsumptionCalculator {

    /**
     * 확정 수요가 예측을 소진했다고 보고 총수요를 계산한다.
     *
     * <p>소진량은 {@code min(예측, 확정)}이다. 확정이 예측을 넘어도 예측보다 더 깎을 수는 없다.
     *
     * @param forecastQty       예측 수량. null이면 0
     * @param confirmedOrderQty 확정 수요. null이면 0
     */
    public ForecastConsumptionResult consume(BigDecimal forecastQty, BigDecimal confirmedOrderQty) {
        BigDecimal forecast = requireNonNegative(forecastQty, "forecastQty");
        BigDecimal confirmed = requireNonNegative(confirmedOrderQty, "confirmedOrderQty");

        BigDecimal consumed = forecast.min(confirmed);
        return build(forecast, consumed, confirmed);
    }

    /**
     * 소진량이 별도로 관리되는 경우. 규칙 문서의 공식을 문자 그대로 적용한다.
     *
     * @param consumedQty 이미 소진된 예측량. null이면 0
     */
    public ForecastConsumptionResult consume(
            BigDecimal forecastQty, BigDecimal consumedQty, BigDecimal confirmedOrderQty) {

        BigDecimal forecast = requireNonNegative(forecastQty, "forecastQty");
        BigDecimal consumed = requireNonNegative(consumedQty, "consumedQty");
        BigDecimal confirmed = requireNonNegative(confirmedOrderQty, "confirmedOrderQty");

        return build(forecast, consumed, confirmed);
    }

    private ForecastConsumptionResult build(
            BigDecimal forecast, BigDecimal consumed, BigDecimal confirmed) {

        BigDecimal unconsumed = forecast.subtract(consumed);
        if (unconsumed.signum() < 0) {
            unconsumed = BigDecimal.ZERO;   // 예측보다 많이 소진될 수는 없다
        }
        BigDecimal grossDemand = unconsumed.add(confirmed);

        return new ForecastConsumptionResult(forecast, consumed, unconsumed, confirmed, grossDemand);
    }

    private static BigDecimal requireNonNegative(BigDecimal value, String name) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value.signum() < 0) {
            throw new IllegalArgumentException(name + " must not be negative: " + value);
        }
        return value;
    }

    /** 편의 메서드 — 총수요만 필요할 때. */
    public BigDecimal grossDemand(BigDecimal forecastQty, BigDecimal confirmedOrderQty) {
        return consume(forecastQty, confirmedOrderQty).grossDemand();
    }
}
