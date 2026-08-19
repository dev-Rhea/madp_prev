package com.madp.domain.scm.domain.vo;

/**
 * MRP 예외 메시지 등급.
 *
 * <p>ERROR가 하나라도 있으면 배치 상태를 {@code COMPLETED_WITH_ERROR}로 기록한다.
 * 배치 자체는 실패가 아니다 — 계산은 끝났고, 기준정보를 보완해야 한다는 뜻이다.
 */
public enum MrpSeverity {
    WARN,
    ERROR
}
