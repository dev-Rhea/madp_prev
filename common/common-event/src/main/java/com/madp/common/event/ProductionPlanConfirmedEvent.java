package com.madp.common.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 생산계획이 확정되었다. <b>MRP 실행의 트리거</b>다.
 *
 * <p>8월에는 {@code @TransactionalEventListener(AFTER_COMMIT)}로 scm이 받아 MRP 배치를
 * 접수하고, 9월에는 Outbox를 거쳐 Kafka로 나간다.
 *
 * <p><b>커밋 이후여야 한다.</b> 트랜잭션 안에서 MRP를 띄우면 생산계획 저장이 롤백돼도
 * 배치는 이미 돌기 시작한 상태가 된다. 수십만 건을 계산한 뒤 근거가 없어진다.
 *
 * @param planDate 생산 예정일 (Plant 로컬 날짜). MRP의 소요일 기준이 된다
 */
public record ProductionPlanConfirmedEvent(
        Long productionPlanId,
        Long version,
        Long plantId,
        Long lineId,
        Long itemId,
        Long variantId,
        LocalDate planDate,
        BigDecimal plannedQty,
        Instant occurredAt) implements DomainEvent {

    public static final String TYPE = "production.plan.confirmed";

    public ProductionPlanConfirmedEvent {
        Objects.requireNonNull(productionPlanId, "productionPlanId must not be null");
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
