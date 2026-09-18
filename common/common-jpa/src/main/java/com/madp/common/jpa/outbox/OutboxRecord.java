package com.madp.common.jpa.outbox;

import com.madp.common.event.DomainEvent;
import com.madp.common.jpa.inbox.EventEnvelope;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * {@code outbox_event} 한 행. 소비자가 받게 될 봉투(envelope)다.
 *
 * <p><b>이벤트에서 기계적으로 만든다.</b> 호출하는 쪽이 토픽이나 파티션 키를 손으로 고르게
 * 두면 같은 이벤트가 서비스마다 다르게 나간다. {@link DomainEvent}가 이미 종류·애그리거트·
 * 버전·시각을 들고 있으므로 그것만으로 정한다.
 *
 * <ul>
 *   <li>{@code topic} = {@code eventType} — {@code demand.plan.confirmed}</li>
 *   <li>{@code partitionKey} = {@code aggregateType:aggregateId} — 같은 애그리거트의 이벤트가
 *       한 파티션에 모여 <b>순서가 지켜진다.</b> 소비자의 stale 판정이 버전에 기대지만,
 *       순서가 뒤집히면 그 판정이 할 일이 늘어난다</li>
 *   <li>{@code eventId} — 소비자의 {@code processed_event} 키. 재발행해도 같은 값이어야
 *       중복으로 걸러지므로 <b>행을 만들 때 한 번 정하고 바꾸지 않는다</b></li>
 * </ul>
 *
 * @param traceId 요청의 추적 ID. 배치처럼 요청 밖에서 나온 이벤트면 null
 */
public record OutboxRecord(
        UUID eventId,
        String eventType,
        String topic,
        String partitionKey,
        String aggregateType,
        Long aggregateId,
        Long version,
        String payload,
        String traceId,
        Instant occurredAt) {

    public OutboxRecord {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(eventType, "eventType must not be null");
        Objects.requireNonNull(aggregateType, "aggregateType must not be null");
        Objects.requireNonNull(aggregateId, "aggregateId must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }

    public static OutboxRecord of(DomainEvent event, String payload, String traceId, UUID eventId) {
        Objects.requireNonNull(event, "event must not be null");
        return new OutboxRecord(
                eventId,
                event.eventType(),
                event.eventType(),
                event.aggregateType() + ":" + event.aggregateId(),
                event.aggregateType(),
                event.aggregateId(),
                event.aggregateVersion(),
                payload,
                traceId,
                event.occurredAt());
    }

    /**
     * 소비자가 받을 봉투. 릴레이가 이 행을 발행할 때 싣는 것과 같다.
     *
     * <p>{@code eventId}를 그대로 넘기는 것이 핵심이다. 재발행돼도 같은 값이라야 소비자의
     * {@code processed_event}가 중복으로 걸러낸다.
     */
    public EventEnvelope toEnvelope() {
        return new EventEnvelope(eventId, eventType, topic, aggregateType, aggregateId,
                version, payload, traceId, occurredAt);
    }
}
