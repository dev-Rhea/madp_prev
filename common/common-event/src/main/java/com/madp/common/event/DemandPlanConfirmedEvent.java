package com.madp.common.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * 수요계획이 확정되었다.
 *
 * <p>생산계획(MPS)이 이 이벤트를 받아 계획 수립 대상으로 삼는다. 8월에는
 * {@code @TransactionalEventListener(AFTER_COMMIT)}로 같은 프로세스 안에서 처리하고,
 * 9월에는 Outbox를 거쳐 Kafka로 나간다.
 *
 * <p><b>커밋 이후에 처리해야 한다.</b> 트랜잭션 안에서 리스너를 돌리면 수요계획 저장이
 * 롤백돼도 후속 처리는 이미 일어난 상태가 된다.
 *
 * <p><b>payload에 엔티티를 넣지 않는다.</b> 값만 담는다 — 엔티티를 실으면 그것이 곧
 * 도메인 간 계약이 되어버려 9월에 분리할 수 없다.
 *
 * @param demandPlanId   확정된 수요계획 ID
 * @param version        낙관적 락 버전. 9월 stale 판정용
 * @param salesChannelId 판매 채널
 * @param itemId         품목
 * @param variantId      사양. 없으면 null
 * @param yearMonth      계획 연월 ({@code yyyy-MM})
 * @param targetQty      목표 수량
 * @param occurredAt     확정 시각 (UTC)
 */
public record DemandPlanConfirmedEvent(
        Long demandPlanId,
        Long version,
        Long salesChannelId,
        Long itemId,
        Long variantId,
        String yearMonth,
        BigDecimal targetQty,
        Instant occurredAt) implements DomainEvent {

    public static final String TYPE = "demand.plan.confirmed";

    public DemandPlanConfirmedEvent {
        Objects.requireNonNull(demandPlanId, "demandPlanId must not be null");
        Objects.requireNonNull(yearMonth, "yearMonth must not be null");
        Objects.requireNonNull(targetQty, "targetQty must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }

    @Override
    public String eventType() {
        return TYPE;
    }

    @Override
    public String aggregateType() {
        return "demand_plan";
    }

    @Override
    public Long aggregateId() {
        return demandPlanId;
    }

    @Override
    public Long aggregateVersion() {
        return version;
    }
}
