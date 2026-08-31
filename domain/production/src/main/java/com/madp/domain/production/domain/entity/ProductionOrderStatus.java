package com.madp.domain.production.domain.entity;

import java.util.Set;

/**
 * 생산순서 상태.
 *
 * <p><b>역방향 전이를 막는다.</b> COMPLETED에서 PLANNED로 돌아가면 "만들었다"는 사실이
 * 사라진다. 잘못 완료 처리한 경우의 정정은 상태 되돌리기가 아니라 별도 취소 기록으로
 * 해야 추적이 남는다 — 9월 과제다.
 */
public enum ProductionOrderStatus {

    /** 순서만 잡힌 상태. 순번 조정이 가능하다. */
    PLANNED,

    /** 라인에 올라갔다. <b>순번을 바꿀 수 없다.</b> */
    IN_PROGRESS,

    /** 끝났다. 더 이상 전이하지 않는다. */
    COMPLETED;

    private static final Set<ProductionOrderStatus> FROM_PLANNED =
            Set.of(IN_PROGRESS, COMPLETED);

    /**
     * PLANNED에서 COMPLETED로 바로 갈 수 있게 둔 이유는, 짧은 공정에서 시작과 끝이
     * 한 번에 보고되는 경우가 실제로 있기 때문이다. 중간 상태를 강제하면 없는 사실을
     * 만들어 넣게 된다.
     */
    public boolean canTransitionTo(ProductionOrderStatus next) {
        if (next == null || next == this) {
            return false;
        }
        return switch (this) {
            case PLANNED -> FROM_PLANNED.contains(next);
            case IN_PROGRESS -> next == COMPLETED;
            case COMPLETED -> false;
        };
    }

    public boolean isResequenceable() {
        return this == PLANNED;
    }

    public boolean isFinished() {
        return this == COMPLETED;
    }
}
