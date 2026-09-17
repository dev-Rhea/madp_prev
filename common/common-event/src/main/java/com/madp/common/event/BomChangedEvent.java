package com.madp.common.event;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * BOM 구성이 바뀌었다. <b>Low-Level Code가 낡았다는 신호</b>다.
 *
 * <p><b>받는 쪽은 재계산하지 않고 {@code is_dirty}만 세운다.</b> BOM 등록 한 건마다
 * 50만 간선을 다시 훑으면 등록 API가 감당하지 못한다. 실제 계산은 MRP 배치 시작 시
 * 한 번에 한다 ({@code madp.scm.mrp.llc.recalculate-on-start}).
 *
 * <p><b>영향 범위를 좁히려 하지 않는다.</b> LLC는 그래프 전체를 보고 정해지므로 간선
 * 하나가 바뀌면 어디의 레벨이든 흔들릴 수 있다. 그래서 이 이벤트는 "무언가 바뀌었다"는
 * 신호로만 쓰고, 재계산은 전량이다.
 *
 * @param affectedItemIds 직접 관련된 품목 (상위·하위). 추적용이며 재계산 범위가 아니다
 */
public record BomChangedEvent(
        Long parentItemId,
        List<Long> affectedItemIds,
        String changeType,
        Instant occurredAt) implements DomainEvent {

    public static final String TYPE = "master.bom.changed";

    /** 구성 추가. */
    public static final String REGISTERED = "REGISTERED";

    /** 구성 비활성화. */
    public static final String DEACTIVATED = "DEACTIVATED";

    public BomChangedEvent {
        Objects.requireNonNull(parentItemId, "parentItemId must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        affectedItemIds = List.copyOf(
                Objects.requireNonNull(affectedItemIds, "affectedItemIds must not be null"));
    }

    public static BomChangedEvent registered(Long parentItemId, List<Long> childItemIds,
                                             Instant occurredAt) {
        return new BomChangedEvent(parentItemId, childItemIds, REGISTERED, occurredAt);
    }

    @Override
    public String eventType() {
        return TYPE;
    }

    @Override
    public String aggregateType() {
        return "item";
    }

    @Override
    public Long aggregateId() {
        return parentItemId;
    }

    /** BOM은 애그리거트 버전을 따로 두지 않는다. 9월에 리비전이 생기면 그 값을 싣는다. */
    @Override
    public Long aggregateVersion() {
        return null;
    }
}
