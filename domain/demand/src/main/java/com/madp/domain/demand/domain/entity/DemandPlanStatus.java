package com.madp.domain.demand.domain.entity;

/**
 * 수요계획 상태.
 *
 * <p>DRAFT에서만 수정·삭제가 가능하다. 확정된 계획을 되돌리는 재검토(reopen)는
 * 연결된 생산계획 확정 여부를 따져야 해서(ERR_DM_006) 9월로 미뤘다.
 */
public enum DemandPlanStatus {

    /** 작성 중. 수정·삭제 가능. */
    DRAFT,

    /** 확정. 생산계획 수립의 근거가 되므로 더 이상 손대지 않는다. */
    CONFIRMED;

    public boolean isConfirmed() {
        return this == CONFIRMED;
    }

    public boolean isDraft() {
        return this == DRAFT;
    }
}
