package com.madp.domain.production.application;

import com.madp.common.event.ProductionPlanSnapshotEvent;
import com.madp.domain.production.domain.entity.ProductionPlan;

import java.time.Instant;

/** 확정 생산계획 → 스냅샷 이벤트. 확정과 재동기화가 같은 변환을 쓴다. */
final class ProductionSnapshots {

    private ProductionSnapshots() {
    }

    /** @param plan flush가 끝난 확정 계획 */
    static ProductionPlanSnapshotEvent plan(ProductionPlan plan, Instant occurredAt) {
        if (!plan.getStatus().isConfirmed()) {
            throw new IllegalStateException(
                    "only confirmed plans are published: " + plan.getId());
        }
        return new ProductionPlanSnapshotEvent(
                plan.getId(), plan.getVersion(), plan.getPlantId(), plan.getLineId(),
                plan.getItemId(), plan.getVariantId(), plan.getPlanDate(),
                plan.getPlannedQty(), occurredAt);
    }
}
