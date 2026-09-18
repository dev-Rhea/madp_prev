package com.madp.common.jpa.inbox;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 소비자가 받는 이벤트 한 건. 발행 측 {@code outbox_event} 행과 같은 모양이다.
 *
 * <p>소비자가 판단에 쓰는 것은 셋뿐이다.
 * <ul>
 *   <li>{@code eventId} — 중복 판정. 재발행해도 같은 값이다</li>
 *   <li>{@code aggregateId} · {@code version} — 순서 역전 판정. 같은 애그리거트의
 *       더 새로운 상태를 이미 반영했으면 이 이벤트는 낡은 것이다</li>
 * </ul>
 *
 * @param version 애그리거트 버전. BOM 변경처럼 버전을 싣지 않는 이벤트는 null이고,
 *                그러면 순서 역전은 판정하지 않는다
 * @param traceId 발행 요청의 추적 ID. 요청 밖에서 나온 이벤트면 null
 */
public record EventEnvelope(
        UUID eventId,
        String eventType,
        String topic,
        String aggregateType,
        Long aggregateId,
        Long version,
        String payload,
        String traceId,
        Instant occurredAt) {

    public EventEnvelope {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(eventType, "eventType must not be null");
        Objects.requireNonNull(topic, "topic must not be null");
        Objects.requireNonNull(aggregateType, "aggregateType must not be null");
        Objects.requireNonNull(aggregateId, "aggregateId must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }
}
