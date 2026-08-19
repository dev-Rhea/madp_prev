package com.madp.common.api.dto;

import java.math.BigDecimal;

/**
 * 도메인 간에 오가는 품목 정보. master가 채우고 demand·production·scm이 읽는다.
 *
 * <p><b>엔티티가 아니라 값이다.</b> `Item` 엔티티를 그대로 넘기면 그것이 도메인 간 계약이
 * 되어 9월에 분리할 수 없고, 지연 로딩이 경계를 넘어 새어 나간다.
 *
 * <p>MRP 계산에 필요한 필드까지 담는다 — scm이 이 값으로 `ItemSupplyPolicy`를 만든다.
 *
 * @param leadTimeDays 리드타임. null이면 MRP가 ERR_SC_904로 기록하고 skip한다
 */
public record ItemInfo(
        long itemId,
        String itemCode,
        String name,
        String itemType,
        String unit,
        Long plantId,
        Integer leadTimeDays,
        LotSizingPolicy lotSizingPolicy,
        BigDecimal lotSize,
        Integer poqPeriods,
        BigDecimal moq,
        BigDecimal roundingValue,
        BigDecimal safetyStock,
        String setupGroup,
        boolean deleted) {

    /** 하위 품목을 가질 수 있는지. ROH는 불가. */
    public boolean canHaveComponents() {
        return !"ROH".equals(itemType);
    }

    /** 생산 대상인지. order_type(WO/PO) 판단의 기본 근거. */
    public boolean isManufactured() {
        return "FERT".equals(itemType) || "HALB".equals(itemType);
    }
}
