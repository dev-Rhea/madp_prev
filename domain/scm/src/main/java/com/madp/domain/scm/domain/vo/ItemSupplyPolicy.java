package com.madp.domain.scm.domain.vo;

import com.madp.common.api.dto.LotSizingPolicy;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * 발주 수량 산출에 필요한 품목 속성만 추린 값 객체.
 *
 * <p><b>왜 Item 엔티티를 직접 쓰지 않는가</b> — 「날짜·수량 계산 규칙」 6장의 인터페이스
 * 예시는 {@code calculate(BigDecimal, Item)}이지만, {@code Item}은 {@code domain/master}에
 * 있다. scm이 master를 직접 참조하면 ArchUnit 규칙(도메인 모듈 간 참조 금지)에 걸리고,
 * 9월 서비스 분리 때 그대로 순환 의존이 된다. 필요한 필드만 담은 값 객체를 경유하면
 * 도메인 서비스가 순수하게 유지되고, 이 객체를 채우는 책임은 application 계층으로 간다.
 *
 * @param itemId          품목 ID
 * @param lotSizingPolicy Lot Sizing 정책
 * @param lotSize         FOQ 로트 크기. FOQ가 아니면 null
 * @param minimumOrderQty 최소 발주 수량. 없으면 null
 * @param roundingValue   발주 배수. 없으면 null
 * @param unit            수량 단위. EA 등 정수 단위면 올림 보정 대상
 */
public record ItemSupplyPolicy(
        long itemId,
        LotSizingPolicy lotSizingPolicy,
        BigDecimal lotSize,
        BigDecimal minimumOrderQty,
        BigDecimal roundingValue,
        String unit) {

    public ItemSupplyPolicy {
        Objects.requireNonNull(lotSizingPolicy, "lotSizingPolicy must not be null");
    }

    /** 제약이 전혀 없는 L4L 품목. */
    public static ItemSupplyPolicy lotForLot(long itemId, String unit) {
        return new ItemSupplyPolicy(itemId, LotSizingPolicy.L4L, null, null, null, unit);
    }

    /** 고정 로트 품목. */
    public static ItemSupplyPolicy fixedOrderQty(long itemId, String unit, BigDecimal lotSize) {
        return new ItemSupplyPolicy(itemId, LotSizingPolicy.FOQ, lotSize, null, null, unit);
    }

    public ItemSupplyPolicy withMinimumOrderQty(BigDecimal moq) {
        return new ItemSupplyPolicy(itemId, lotSizingPolicy, lotSize, moq, roundingValue, unit);
    }

    public ItemSupplyPolicy withRoundingValue(BigDecimal roundingValue) {
        return new ItemSupplyPolicy(itemId, lotSizingPolicy, lotSize, minimumOrderQty, roundingValue, unit);
    }

    public boolean hasMinimumOrderQty() {
        return minimumOrderQty != null && minimumOrderQty.signum() > 0;
    }

    public boolean hasRoundingValue() {
        return roundingValue != null && roundingValue.signum() > 0;
    }
}
