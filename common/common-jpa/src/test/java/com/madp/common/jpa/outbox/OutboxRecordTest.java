package com.madp.common.jpa.outbox;

import com.madp.common.event.BomChangedEvent;
import com.madp.common.event.DemandPlanConfirmedEvent;
import com.madp.common.jpa.inbox.EventEnvelope;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("OutboxRecord — 이벤트에서 봉투를 만든다")
class OutboxRecordTest {

    private static final Instant AT = Instant.parse("2026-09-17T01:00:00Z");
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private static DemandPlanConfirmedEvent demandConfirmed() {
        return new DemandPlanConfirmedEvent(3018L, 4L, 1L, 1001L, null, "2026-09",
                new BigDecimal("3000"), AT);
    }

    @Test
    @DisplayName("토픽·애그리거트·버전·시각은 이벤트가 정한다")
    void fieldsComeFromTheEvent() {
        OutboxRecord record = OutboxRecord.of(demandConfirmed(), "{}", "trace-1", ID);

        assertThat(record.eventId()).isEqualTo(ID);
        assertThat(record.eventType()).isEqualTo("demand.plan.confirmed");
        assertThat(record.topic()).isEqualTo("demand.plan.confirmed");
        assertThat(record.aggregateType()).isEqualTo("demand_plan");
        assertThat(record.aggregateId()).isEqualTo(3018L);
        assertThat(record.version()).isEqualTo(4L);
        assertThat(record.occurredAt()).isEqualTo(AT);
        assertThat(record.traceId()).isEqualTo("trace-1");
    }

    @Test
    @DisplayName("★ 파티션 키에 애그리거트 종류가 들어간다 — 품목 1001과 수요계획 1001이 섞이지 않는다")
    void partitionKeyIsQualifiedByAggregateType() {
        OutboxRecord bom = OutboxRecord.of(
                BomChangedEvent.registered(1001L, List.of(2001L), AT), "{}", null, ID);
        OutboxRecord demand = OutboxRecord.of(new DemandPlanConfirmedEvent(1001L, 0L, 1L, 1L,
                null, "2026-09", BigDecimal.ONE, AT), "{}", null, ID);

        assertThat(bom.partitionKey()).isEqualTo("item:1001");
        assertThat(demand.partitionKey()).isEqualTo("demand_plan:1001");
    }

    @Test
    @DisplayName("버전이 없는 애그리거트도 기록한다 — BOM 변경은 품목 버전을 싣지 않는다")
    void versionMayBeAbsent() {
        OutboxRecord record = OutboxRecord.of(
                BomChangedEvent.registered(1001L, List.of(2001L), AT), "{}", null, ID);

        assertThat(record.version()).isNull();
        assertThat(record.traceId()).isNull();
    }

    @Test
    @DisplayName("★ 소비자 봉투가 같은 eventId를 싣는다 — 재발행돼도 중복으로 걸러진다")
    void envelopeKeepsEventId() {
        OutboxRecord record = OutboxRecord.of(demandConfirmed(), "{\"a\":1}", "trace-1", ID);

        EventEnvelope envelope = record.toEnvelope();

        assertThat(envelope.eventId()).isEqualTo(ID);
        assertThat(envelope.topic()).isEqualTo("demand.plan.confirmed");
        assertThat(envelope.aggregateType()).isEqualTo("demand_plan");
        assertThat(envelope.aggregateId()).isEqualTo(3018L);
        assertThat(envelope.version()).isEqualTo(4L);
        assertThat(envelope.payload()).isEqualTo("{\"a\":1}");
        assertThat(envelope.traceId()).isEqualTo("trace-1");
    }

    @Test
    @DisplayName("payload 없는 행은 만들지 않는다")
    void payloadIsRequired() {
        assertThatThrownBy(() -> OutboxRecord.of(demandConfirmed(), null, null, ID))
                .isInstanceOf(NullPointerException.class);
    }
}
