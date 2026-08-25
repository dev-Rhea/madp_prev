package com.madp.domain.scm.domain.vo;

import java.time.LocalDate;

/**
 * 자재 위험도. {@code mrp_result.risk_level}에 저장되고 SC-32 조회의 필터가 된다.
 *
 * <p><b>비율이 아니라 날짜로 판정한다.</b> {@code (재고+발주잔량)/소요량} 같은 비율에는
 * 시점 개념이 없어서 "지금 발주해도 늦는지"를 답하지 못한다. 리드타임을 역산한
 * 발주 착수일과 오늘을 비교해야 그 질문에 답이 나온다.
 */
public enum RiskLevel {

    /** 이미 늦었거나 안전재고가 깨진다. */
    HIGH,

    /** 곧 발주해야 한다. */
    MEDIUM,

    /** 여유가 있다. */
    LOW;

    /**
     * 이 위험도가 { other}보다 심각한가.
     *
     * <p>선언 순서가 곧 심각도 순서이지만 그 사실에 기대어 { compareTo}를 직접 쓰면
     * 읽는 쪽이 ordinal 방향을 매번 되짚어야 한다. 상수 순서를 바꾸는 순간 조용히
     * 뒤집히는 종류의 코드다.
     */
    public boolean isMoreSevereThan(RiskLevel other) {
        return other != null && compareTo(other) < 0;
    }

    /** 둘 중 더 심각한 쪽. 품목 단위로 여러 소요일을 묶을 때 쓴다. */
    public static RiskLevel worst(RiskLevel first, RiskLevel second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return first.isMoreSevereThan(second) ? first : second;
    }

    /**
     * ERD의 판정 기준.
     *
     * <p>안전재고 미달이 HIGH인 이유는 발주일과 무관하게 이미 결품 위험 구간에
     * 들어가 있기 때문이다. 날짜만 보면 이 상황이 LOW로 나온다.
     *
     * @param orderReleaseDate    발주 착수일. 산출하지 못했으면 {@code null} → HIGH
     * @param belowSafetyStock    안전재고 미달 여부
     * @param mediumThresholdDays 이 일수 안에 발주해야 하면 MEDIUM
     */
    public static RiskLevel of(LocalDate orderReleaseDate, boolean belowSafetyStock,
                               LocalDate today, int mediumThresholdDays) {
        if (orderReleaseDate == null || belowSafetyStock) {
            return HIGH;
        }
        if (orderReleaseDate.isBefore(today)) {
            return HIGH;
        }
        return orderReleaseDate.isAfter(today.plusDays(mediumThresholdDays)) ? LOW : MEDIUM;
    }
}
