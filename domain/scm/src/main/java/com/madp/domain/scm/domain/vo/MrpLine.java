package com.madp.domain.scm.domain.vo;

import com.madp.common.api.dto.LotSizingPolicy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * MRP 계산 결과 한 줄. {@code mrp_result} 한 행에 대응한다.
 *
 * <p><b>계산 구성 요소를 전부 담는다.</b> 순소요량만 저장하면 MRP가 블랙박스가 되고,
 * 값이 이상할 때 어디서 틀어졌는지 추적할 수 없다. 총소요·스크랩반영·재고·입고예정·
 * 안전재고를 모두 남겨 이 줄만 보고 검산이 되게 한다.
 *
 * <pre>
 *   netRequirement = scrapAdjusted − onHand − scheduledReceipt + safetyStock   (음수는 0)
 *   plannedOrderQty = LotSizing(netRequirement) → MOQ → 배수 → 정수 보정
 *   orderReleaseDate = requireDate − leadTime   (WO는 가동일, PO는 달력일)
 * </pre>
 *
 * @param itemType         FERT / HALB / ROH. 목록 필터가 쓴다 — 스키마 간 조인을 할 수
 *                         없으므로 계산 시점 값을 함께 남긴다
 * @param lotSize          적용된 Lot Sizing 파라미터. 품목 마스터가 나중에 바뀌어도
 *                         이 회차의 근거는 남아야 한다
 * @param orderReleaseDate 발주 착수일. skip된 품목은 null
 * @param exceptions       이 줄에 붙은 MRP 예외 메시지 (900번대)
 */
public record MrpLine(
        long itemId,
        String itemCode,
        String itemType,
        int lowLevelCode,
        LocalDate requireDate,
        BigDecimal grossRequirement,
        BigDecimal scrapAdjusted,
        BigDecimal onHand,
        BigDecimal scheduledReceipt,
        BigDecimal safetyStock,
        BigDecimal netRequirement,
        LotSizingPolicy lotSizingPolicy,
        BigDecimal lotSize,
        BigDecimal plannedOrderQty,
        LocalDate orderReleaseDate,
        OrderType orderType,
        Integer leadTimeDays,
        List<MrpExceptionCode> exceptions) {

    public MrpLine {
        Objects.requireNonNull(requireDate, "requireDate must not be null");
        exceptions = List.copyOf(
                Objects.requireNonNull(exceptions, "exceptions must not be null"));
    }

    /** 발주가 필요한 줄인지. 순소요 0이면 결과 행 자체를 만들지 않지만, 방어적으로 둔다. */
    public boolean requiresOrder() {
        return plannedOrderQty != null && plannedOrderQty.signum() > 0;
    }

    /** 계산이 중단되어 발주일을 내지 못한 줄. ERR_SC_904가 대표적이다. */
    public boolean isSkipped() {
        return orderReleaseDate == null;
    }

    public boolean hasError() {
        return exceptions.stream().anyMatch(MrpExceptionCode::isError);
    }

    /**
     * 위험도. 「날짜·수량 계산 규칙」 7장과 ERD의 판정 기준을 따른다.
     *
     * <p>이 판정이 8/25 SupplyRisk로 승격된다.
     */
    public RiskLevel riskLevel(LocalDate today, int mediumThresholdDays) {
        return RiskLevel.of(orderReleaseDate, belowSafetyStock(), today, mediumThresholdDays);
    }

    /** 현재고가 안전재고에 못 미치는가. ERR_SC_902와 같은 조건이다. */
    public boolean belowSafetyStock() {
        return safetyStock != null && safetyStock.signum() > 0
                && onHand != null && onHand.compareTo(safetyStock) < 0;
    }
}
