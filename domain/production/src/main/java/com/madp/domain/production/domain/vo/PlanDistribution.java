package com.madp.domain.production.domain.vo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * 월 계획을 일 단위로 쪼갠 결과.
 *
 * @param allocations 가동일별 배분량. 날짜 오름차순
 * @param warnings    CAPA 초과 경고. 없으면 빈 목록
 */
public record PlanDistribution(
        List<DailyPlanAllocation> allocations,
        List<CapacityWarning> warnings) {

    public PlanDistribution {
        allocations = List.copyOf(Objects.requireNonNull(allocations, "allocations must not be null"));
        warnings = List.copyOf(Objects.requireNonNull(warnings, "warnings must not be null"));
    }

    /**
     * 배분 총합. <b>원래 목표 수량과 정확히 일치해야 한다.</b>
     *
     * <p>분배에서 가장 흔한 사고가 나머지를 흘려 총합이 어긋나는 것이다. 이 값을 목표
     * 수량과 대조하는 것이 가장 값싼 검증이다.
     */
    public BigDecimal totalQuantity() {
        BigDecimal total = BigDecimal.ZERO;
        for (DailyPlanAllocation allocation : allocations) {
            total = total.add(allocation.quantity());
        }
        return total;
    }

    public BigDecimal quantityOn(LocalDate date) {
        return allocations.stream()
                .filter(a -> a.date().equals(date))
                .map(DailyPlanAllocation::quantity)
                .findFirst()
                .orElse(BigDecimal.ZERO);
    }

    public boolean hasWarnings() {
        return !warnings.isEmpty();
    }

    public int dayCount() {
        return allocations.size();
    }
}
