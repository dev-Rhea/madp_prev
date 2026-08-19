package com.madp.domain.production.domain.vo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 하루치 생산 배분량.
 *
 * @param date     가동일 (Plant 로컬 날짜)
 * @param quantity 그날 생산할 수량
 */
public record DailyPlanAllocation(LocalDate date, BigDecimal quantity) {

    public DailyPlanAllocation {
        Objects.requireNonNull(date, "date must not be null");
        Objects.requireNonNull(quantity, "quantity must not be null");
    }
}
