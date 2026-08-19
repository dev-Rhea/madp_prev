package com.madp.domain.production.domain.vo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 라인 CAPA 초과 경고 (ERR_PP_014).
 *
 * <p>에러가 아니라 응답에 실려 나가는 정보다. 8월에는 자동 평준화를 하지 않으므로,
 * 어느 날 얼마나 넘쳤는지를 그대로 보여주고 계획자가 조정하게 한다.
 *
 * @param date     초과가 발생한 날
 * @param capacity 라인 일일 생산능력
 * @param planned  배분된 계획 수량
 */
public record CapacityWarning(LocalDate date, BigDecimal capacity, BigDecimal planned) {

    public static final String CODE = "ERR_PP_014";

    public CapacityWarning {
        Objects.requireNonNull(date, "date must not be null");
        Objects.requireNonNull(capacity, "capacity must not be null");
        Objects.requireNonNull(planned, "planned must not be null");
    }

    public String errorCode() {
        return CODE;
    }

    /** 초과분. */
    public BigDecimal excess() {
        return planned.subtract(capacity);
    }
}
