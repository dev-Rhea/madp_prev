package com.madp.common.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 확정된 생산계획 한 건의 상태. scm Read-Model이 MRP의 최상위 수요로 읽는다.
 *
 * <p><b>확정된 계획만 나간다.</b> DRAFT는 언제든 바뀌어 자재 소요의 근거가 될 수 없고
 * (ERR_SC_061), 확정 뒤에는 수정·삭제가 막힌다. 그래서 scm이 알아야 할 상태 변화는 확정
 * 하나뿐이다.
 *
 * <p>{@link ProductionPlanConfirmedEvent}와 따로 둔다. 그쪽은 "확정했다"는 <b>사건</b>이라
 * 받은 쪽이 MRP를 띄운다. 이쪽은 <b>상태</b>라 재동기화 때 몇 번이든 다시 보낼 수 있다 —
 * 사건을 재발행하면 옛 계획마다 MRP가 다시 뜬다.
 *
 * @param version 계획의 낙관적 락 값 (flush 뒤)
 */
public record ProductionPlanSnapshotEvent(
        Long productionPlanId,
        Long version,
        Long plantId,
        Long lineId,
        Long itemId,
        Long variantId,
        LocalDate planDate,
        BigDecimal plannedQty,
        Instant occurredAt) implements DomainEvent {

    public static final String TYPE = "production.plan.snapshot";

    public ProductionPlanSnapshotEvent {
        Objects.requireNonNull(productionPlanId, "productionPlanId must not be null");
        Objects.requireNonNull(version, "version must not be null");
        Objects.requireNonNull(plantId, "plantId must not be null");
        Objects.requireNonNull(itemId, "itemId must not be null");
        Objects.requireNonNull(planDate, "planDate must not be null");
        Objects.requireNonNull(plannedQty, "plannedQty must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }

    @Override
    public String eventType() {
        return TYPE;
    }

    @Override
    public String aggregateType() {
        return "production_plan";
    }

    @Override
    public Long aggregateId() {
        return productionPlanId;
    }

    @Override
    public Long aggregateVersion() {
        return version;
    }
}
