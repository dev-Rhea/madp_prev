package com.madp.domain.scm.domain.vo;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * MRP 한 회차의 계산 결과.
 *
 * @param lines        품목·소요일별 결과. LLC 순서로 정렬된다
 * @param peggingLinks 소요 발생 근거
 * @param maxLevel     실제로 처리한 최대 레벨
 */
public record MrpCalculation(
        List<MrpLine> lines,
        List<PeggingLink> peggingLinks,
        int maxLevel) {

    public MrpCalculation {
        lines = List.copyOf(Objects.requireNonNull(lines, "lines must not be null"));
        peggingLinks = List.copyOf(
                Objects.requireNonNull(peggingLinks, "peggingLinks must not be null"));
    }

    /** ERROR 등급이 하나라도 있으면 배치는 COMPLETED_WITH_ERROR로 끝난다. */
    public boolean hasError() {
        return lines.stream().anyMatch(MrpLine::hasError);
    }

    /** 예외 코드별 건수. 배치 요약과 SC-31 조회에 쓴다. */
    public Map<MrpExceptionCode, Long> exceptionCounts() {
        return lines.stream()
                .flatMap(line -> line.exceptions().stream())
                .collect(java.util.stream.Collectors.groupingBy(
                        code -> code, java.util.stream.Collectors.counting()));
    }

    /** 발주가 필요한 줄 수. */
    public long orderCount() {
        return lines.stream().filter(MrpLine::requiresOrder).count();
    }

    /** 계획 발주 수량 총합. 검산용. */
    public BigDecimal totalPlannedOrderQty() {
        return lines.stream()
                .map(MrpLine::plannedOrderQty)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
