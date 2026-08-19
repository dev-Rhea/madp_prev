package com.madp.domain.production.domain.vo;

/**
 * 라인 생산능력 검증 모드. {@code madp.production.capacity.mode}와 대응한다.
 */
public enum CapacityMode {

    /**
     * 8월 기본값 — 초과해도 등록을 허용하고 경고만 남긴다.
     *
     * <p>자동 평준화를 하지 않기로 했으므로, 시스템이 계획을 임의로 깎는 대신
     * 계획자가 판단할 수 있게 정보만 준다.
     */
    INFINITE,

    /** 9월 — 초과하면 ERR_PP_014로 거부한다. */
    FINITE
}
