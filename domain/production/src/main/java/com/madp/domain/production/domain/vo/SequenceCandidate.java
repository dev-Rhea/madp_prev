package com.madp.domain.production.domain.vo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 순서를 정할 대상 하나. 확정 생산계획에서 만들어진다.
 *
 * @param dueDate    납기. 생산계획의 {@code planDate}다. 대상일보다 이르면 지연분이며,
 *                   EDD 정렬이 그것을 자동으로 맨 앞에 놓는다
 * @param setupGroup 셋업 전환 판정 키. 도장 라인이면 색이다. <b>null이면 미지정</b>이고
 *                   다른 미지정과도 같은 그룹으로 보지 않는다
 */
public record SequenceCandidate(
        long productionPlanId,
        long itemId,
        Long variantId,
        BigDecimal qty,
        LocalDate dueDate,
        String setupGroup,
        String optionCode) {

    public SequenceCandidate {
        Objects.requireNonNull(dueDate, "dueDate must not be null");
        Objects.requireNonNull(qty, "qty must not be null");
        if (qty.signum() <= 0) {
            throw new IllegalArgumentException("qty must be positive: " + qty);
        }
    }

    /** 대상일보다 납기가 이른 지연분인가. 순서 화면에서 따로 표시할 건이다. */
    public boolean isBacklog(LocalDate targetDate) {
        return dueDate.isBefore(targetDate);
    }
}
