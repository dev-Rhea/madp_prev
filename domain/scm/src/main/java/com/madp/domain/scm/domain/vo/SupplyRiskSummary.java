package com.madp.domain.scm.domain.vo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 품목 하나의 위험 요약. {@code GET /supply-risks/{itemId}}가 돌려준다.
 *
 * <p><b>여러 소요일을 하나로 접는다.</b> 같은 볼트라도 9/8분과 9/10분은 별개 발주지만,
 * 계획자가 먼저 알아야 하는 것은 "이 부품이 지금 문제인가"이고 그 답은 <b>가장 심각한
 * 줄</b>이 정한다. 나머지는 {@code lines}에 그대로 남겨 파고들 수 있게 한다.
 *
 * @param worstRisk        구간 안에서 가장 심각한 위험도
 * @param earliestRelease  가장 빠른 발주 착수일. 실제로 언제까지 손을 써야 하는지
 * @param highCount        HIGH로 판정된 줄 수
 * @param totalOrderQty    구간 전체 계획 발주 수량 합
 */
public record SupplyRiskSummary(
        long itemId,
        String itemCode,
        String itemType,
        RiskLevel worstRisk,
        LocalDate earliestRelease,
        int lineCount,
        int highCount,
        BigDecimal totalOrderQty,
        List<SupplyRisk> lines) {

    public SupplyRiskSummary {
        lines = List.copyOf(Objects.requireNonNull(lines, "lines must not be null"));
    }

    /**
     * 위험 줄들을 품목 단위로 접는다.
     *
     * @param lines 같은 품목의 줄. 비어 있으면 안 된다
     */
    public static SupplyRiskSummary of(long itemId, List<SupplyRisk> lines) {
        if (lines.isEmpty()) {
            throw new IllegalArgumentException("lines must not be empty for item " + itemId);
        }
        SupplyRisk first = lines.getFirst();

        RiskLevel worst = null;
        LocalDate earliest = null;
        int high = 0;
        BigDecimal total = BigDecimal.ZERO;

        for (SupplyRisk line : lines) {
            worst = RiskLevel.worst(worst, line.assessedRisk());
            if (line.assessedRisk() == RiskLevel.HIGH) {
                high++;
            }
            if (line.orderReleaseDate() != null
                    && (earliest == null || line.orderReleaseDate().isBefore(earliest))) {
                earliest = line.orderReleaseDate();
            }
            if (line.plannedOrderQty() != null) {
                total = total.add(line.plannedOrderQty());
            }
        }

        return new SupplyRiskSummary(
                itemId, first.itemCode(), first.itemType(), worst, earliest,
                lines.size(), high, total,
                lines.stream()
                        .sorted(Comparator.comparing(SupplyRisk::requireDate))
                        .toList());
    }
}
