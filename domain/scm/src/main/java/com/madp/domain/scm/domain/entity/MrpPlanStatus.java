package com.madp.domain.scm.domain.entity;

/**
 * MRP 한 회차의 실행 상태.
 *
 * <p><b>{@code COMPLETED_WITH_ERROR}가 따로 있는 이유.</b> 리드타임 미설정 품목을 만나
 * skip했다면 배치는 끝났지만 결과는 불완전하다. 이걸 COMPLETED로 표시하면 계획자가
 * 구멍 난 계획을 정상으로 믿게 되고, FAILED로 표시하면 나머지 멀쩡한 결과까지 버리게 된다.
 */
public enum MrpPlanStatus {

    /** 실행 중. 분산 락이 걸려 있는 구간이다. */
    RUNNING,

    /** 정상 완료. */
    COMPLETED,

    /** 완료했으나 ERROR 등급 예외가 있다 — 결과에 skip된 품목이 있다. */
    COMPLETED_WITH_ERROR,

    /** 계산 자체가 중단됐다. 결과 행이 없거나 신뢰할 수 없다. */
    FAILED;

    public boolean isFinished() {
        return this != RUNNING;
    }
}
