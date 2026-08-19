package com.madp.common.api.dto;

/**
 * Lot Sizing 정책. {@code madp.scm.mrp.lot-sizing.enabled-policies}가 8월 활성 범위를 정한다.
 */
public enum LotSizingPolicy {

    /** Lot for Lot — 순소요량 그대로. 재고를 남기지 않는다. */
    L4L,

    /** Fixed Order Quantity — 고정 로트 배수로 올린다. */
    FOQ,

    /** Period Order Quantity — 기간 묶음. 9월 구현. */
    POQ,

    /** Minimum Order Quantity 전용 정책. 9월 구현. */
    MOQ;

    /** 8월에 실제 계산이 가능한 정책인지. */
    public boolean isImplemented() {
        return this == L4L || this == FOQ;
    }
}
