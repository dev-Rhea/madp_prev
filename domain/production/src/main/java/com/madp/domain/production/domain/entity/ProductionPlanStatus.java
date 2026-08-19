package com.madp.domain.production.domain.entity;

/**
 * 생산계획 상태.
 *
 * <p>확정은 MRP의 트리거이므로 되돌릴 수 없다. 되돌리면 이미 산출된 자재 소요의
 * 근거가 사라진다.
 */
public enum ProductionPlanStatus {

    DRAFT,
    CONFIRMED;

    public boolean isConfirmed() {
        return this == CONFIRMED;
    }

    public boolean isDraft() {
        return this == DRAFT;
    }
}
