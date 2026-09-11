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
 *   netRequirement  = scrapAdjusted − projectedOnHand − scheduledReceipt + safetyStock   (음수는 0)
 *   plannedOrderQty = LotSizing(netRequirement) → MOQ → 배수 → 정수 보정
 *   orderReleaseDate = requireDate − leadTime   (WO는 가동일, PO는 달력일)
 *
 *   다음 버킷의 projectedOnHand = projectedOnHand + scheduledReceipt + plannedOrderQty − scrapAdjusted
 * </pre>
 *
 * <p><b>재고는 버킷을 따라 이월된다.</b> 같은 품목의 줄은 소요일 순으로 계산되고, 앞 줄에서
 * 쓰고 남은 것 — 로트 반올림 잉여 포함 — 이 다음 줄의 {@code projectedOnHand}가 된다.
 * 예전에는 줄마다 현재고를 새로 빼서 재고 300이 버킷 6개에서 6번 쓰였고, 재고가 넉넉한
 * 품목은 매 버킷 순소요 0이 나와 <b>부족분 전체가 발주되지 않았다.</b>
 *
 * <p>이월해도 이 줄 하나로 검산된다. 위 식의 재료가 전부 이 줄에 있고, 다음 줄의
 * 출발점도 이 줄의 값으로만 정해진다.
 *
 * @param onHand           현재고. 회차 시작 시점의 실물이며 <b>모든 버킷에서 같다.</b>
 *                         위험도의 안전재고 미달 판정 재료다
 * @param projectedOnHand  이 버킷 시작 시점의 예상 가용재고. 첫 버킷은 {@code onHand}와 같다
 * @param scheduledReceipt 이 버킷 구간에 도착하는 입고예정. 누계가 아니다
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
        BigDecimal projectedOnHand,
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

    /**
     * 다음 버킷이 넘겨받을 예상 가용재고.
     *
     * <p>계산이 막힌 줄(skip)은 발주가 0이라 음수가 될 수 있다. 0에서 자른다 — 음수 재고는
     * {@code NetRequirementCalculator}가 데이터 오류로 보고 배치를 멈추는 값이고, 부족분은
     * 이미 이 줄의 예외로 드러나 있다.
     */
    public BigDecimal projectedOnHandAfter() {
        BigDecimal after = projectedOnHand.add(scheduledReceipt).add(plannedOrderQty)
                .subtract(scrapAdjusted);
        return after.signum() < 0 ? BigDecimal.ZERO : after;
    }

    /** 현재고가 안전재고에 못 미치는가. ERR_SC_902와 같은 조건이다. */
    public boolean belowSafetyStock() {
        return safetyStock != null && safetyStock.signum() > 0
                && onHand != null && onHand.compareTo(safetyStock) < 0;
    }
}
