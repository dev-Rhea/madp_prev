package com.madp.domain.production.domain.service;

import com.madp.domain.production.domain.vo.CapacityWarning;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 월→일 분배 중 발생하는 비즈니스 오류.
 *
 * <p>도메인 서비스를 순수하게 유지하려고 common-web의 {@code BusinessException}을 쓰지 않는다.
 */
public class PlanDistributionException extends RuntimeException {

    private final String errorCode;

    private PlanDistributionException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    /** ERR_PP_015 — 비가동일에는 생산계획을 세울 수 없습니다. */
    static PlanDistributionException noWorkingDay() {
        return new PlanDistributionException("ERR_PP_015",
                "no working day available in the target period");
    }

    /** ERR_PP_014 — 라인 생산능력을 초과합니다. FINITE 모드에서만 던진다. */
    static PlanDistributionException capacityExceeded(
            LocalDate date, BigDecimal capacity, BigDecimal planned) {
        return new PlanDistributionException(CapacityWarning.CODE,
                "daily capacity exceeded on " + date + ": capacity=" + capacity
                        + ", planned=" + planned);
    }

    public String errorCode() {
        return errorCode;
    }
}
