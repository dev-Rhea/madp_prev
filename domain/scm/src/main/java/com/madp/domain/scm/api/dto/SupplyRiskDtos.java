package com.madp.domain.scm.api.dto;

import com.madp.domain.scm.domain.vo.OrderType;
import com.madp.domain.scm.domain.vo.RiskLevel;
import com.madp.domain.scm.domain.vo.SupplyRisk;
import com.madp.domain.scm.domain.vo.SupplyRiskSummary;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 자재 위험도 응답. API 명세서 4.4. */
public final class SupplyRiskDtos {

    private SupplyRiskDtos() {
    }

    /**
     * 위험 줄 하나.
     *
     * @param riskLevel      <b>조회 시점 기준</b> 판정
     * @param recordedRisk   MRP 계산 시점에 굳은 판정
     * @param escalated      계산 이후 위험도가 올라갔는가. 화면에서 따로 표시할 건이다
     * @param daysUntilRelease 발주까지 남은 달력일. 음수면 이미 지났다
     */
    public record SupplyRiskLineResponse(
            Long itemId,
            String itemCode,
            String itemType,
            LocalDate requireDate,
            LocalDate orderReleaseDate,
            OrderType orderType,
            Integer leadTimeDays,
            BigDecimal netRequirement,
            BigDecimal plannedOrderQty,
            BigDecimal onHand,
            BigDecimal safetyStock,
            boolean belowSafetyStock,
            RiskLevel riskLevel,
            RiskLevel recordedRisk,
            boolean escalated,
            Long daysUntilRelease) {

        public static SupplyRiskLineResponse from(SupplyRisk risk, LocalDate today) {
            return new SupplyRiskLineResponse(
                    risk.itemId(), risk.itemCode(), risk.itemType(),
                    risk.requireDate(), risk.orderReleaseDate(), risk.orderType(),
                    risk.leadTimeDays(), risk.netRequirement(), risk.plannedOrderQty(),
                    risk.onHand(), risk.safetyStock(), risk.belowSafetyStock(),
                    risk.assessedRisk(), risk.recordedRisk(), risk.escalated(),
                    risk.daysUntilRelease(today));
        }
    }

    /**
     * 부품 하나의 위험 요약.
     *
     * @param assessedAt 판정 기준일. 이 값이 없으면 클라이언트는 "며칠 남았다"가
     *                   무엇을 기준으로 한 값인지 알 수 없다
     */
    public record SupplyRiskSummaryResponse(
            Long mrpPlanId,
            Long itemId,
            String itemCode,
            String itemType,
            RiskLevel worstRisk,
            LocalDate earliestRelease,
            int lineCount,
            int highCount,
            BigDecimal totalOrderQty,
            LocalDate assessedAt,
            List<SupplyRiskLineResponse> lines) {

        public static SupplyRiskSummaryResponse from(SupplyRiskSummary summary,
                                                     Long mrpPlanId, LocalDate today) {
            return new SupplyRiskSummaryResponse(
                    mrpPlanId, summary.itemId(), summary.itemCode(), summary.itemType(),
                    summary.worstRisk(), summary.earliestRelease(),
                    summary.lineCount(), summary.highCount(), summary.totalOrderQty(),
                    today,
                    summary.lines().stream()
                            .map(line -> SupplyRiskLineResponse.from(line, today))
                            .toList());
        }
    }
}
