package com.madp.common.jpa.inbox;

import com.madp.common.jpa.inbox.EventConsumerGuard.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 판정 순서만 본다. 트랜잭션으로 묶이는지는 DB가 있어야 확인되므로
 * {@code EventConsumerGuardIntegrationTest}가 맡는다.
 */
@DisplayName("EventConsumerGuard — 중복과 순서 역전을 따로 막는다")
class EventConsumerGuardTest {

    private static final Instant AT = Instant.parse("2026-09-18T01:00:00Z");

    /** 이벤트 ID를 기억하는 가짜 기록. */
    private final Set<UUID> processed = new HashSet<>();
    private final EventConsumerGuard guard = new EventConsumerGuard(
            envelope -> processed.add(envelope.eventId()));

    /** 애그리거트 ID → 반영된 버전. Read-Model 대신이다. */
    private final Map<Long, Long> readModel = new HashMap<>();
    private final List<UUID> applied = new ArrayList<>();

    private Outcome handle(EventEnvelope envelope) {
        return guard.handle(envelope, readModel::get, e -> {
            applied.add(e.eventId());
            readModel.put(e.aggregateId(), e.version());
        });
    }

    private static EventEnvelope event(long aggregateId, Long version) {
        return new EventEnvelope(UUID.randomUUID(), "master.item.changed", "master.item.changed",
                "item", aggregateId, version, "{}", null, AT);
    }

    @Nested
    @DisplayName("중복")
    class Duplicate {

        @Test
        @DisplayName("★ 같은 이벤트가 두 번 오면 한 번만 반영한다")
        void sameEventTwiceAppliesOnce() {
            EventEnvelope envelope = event(1001L, 1L);

            assertThat(handle(envelope)).isEqualTo(Outcome.APPLIED);
            assertThat(handle(envelope)).isEqualTo(Outcome.DUPLICATE);

            assertThat(applied).containsExactly(envelope.eventId());
        }

        @Test
        @DisplayName("중복이면 버전을 보지도 않는다 — 기록이 먼저다")
        void duplicateIsDecidedBeforeVersion() {
            EventEnvelope envelope = event(1001L, 1L);
            processed.add(envelope.eventId());

            Outcome outcome = guard.handle(envelope,
                    id -> { throw new AssertionError("version must not be read"); },
                    e -> { throw new AssertionError("must not apply"); });

            assertThat(outcome).isEqualTo(Outcome.DUPLICATE);
        }
    }

    @Nested
    @DisplayName("순서 역전")
    class Stale {

        @Test
        @DisplayName("★ 늦게 온 낡은 이벤트는 최신 상태를 덮지 않는다")
        void olderVersionIsSkipped() {
            EventEnvelope v3 = event(1001L, 3L);
            EventEnvelope v2 = event(1001L, 2L);

            assertThat(handle(v3)).isEqualTo(Outcome.APPLIED);
            assertThat(handle(v2)).isEqualTo(Outcome.STALE);

            assertThat(readModel).containsEntry(1001L, 3L);
            assertThat(applied).containsExactly(v3.eventId());
        }

        @Test
        @DisplayName("같은 버전도 낡은 것이다 — 다른 이벤트 ID로 재발행된 같은 상태")
        void sameVersionIsStale() {
            assertThat(handle(event(1001L, 3L))).isEqualTo(Outcome.APPLIED);
            assertThat(handle(event(1001L, 3L))).isEqualTo(Outcome.STALE);
        }

        @Test
        @DisplayName("낡은 이벤트도 처리 기록은 남는다 — 다시 와도 버전을 또 비교하지 않는다")
        void staleEventIsStillRecorded() {
            handle(event(1001L, 3L));
            EventEnvelope v2 = event(1001L, 2L);

            handle(v2);

            assertThat(processed).contains(v2.eventId());
            assertThat(handle(v2)).isEqualTo(Outcome.DUPLICATE);
        }

        @Test
        @DisplayName("다른 애그리거트의 버전과는 비교하지 않는다")
        void versionsArePerAggregate() {
            handle(event(1001L, 5L));

            assertThat(handle(event(1002L, 1L))).isEqualTo(Outcome.APPLIED);
        }

        @Test
        @DisplayName("처음 보는 애그리거트는 버전과 무관하게 반영한다")
        void firstEventForAggregateApplies() {
            assertThat(handle(event(1001L, 7L))).isEqualTo(Outcome.APPLIED);
        }

        @Test
        @DisplayName("버전 없는 이벤트는 순서를 판정하지 않는다 — BOM 변경이 그렇다")
        void versionlessEventIsNeverStale() {
            readModel.put(1001L, 9L);

            assertThat(handle(event(1001L, null))).isEqualTo(Outcome.APPLIED);
        }
    }

    @Test
    @DisplayName("반영이 실패하면 예외가 그대로 올라간다 — 삼키면 트랜잭션이 기록만 커밋한다")
    void applyFailurePropagates() {
        EventEnvelope envelope = event(1001L, 1L);

        assertThatThrownBy(() -> guard.handle(envelope, id -> null,
                e -> { throw new IllegalStateException("boom"); }))
                .isInstanceOf(IllegalStateException.class);
    }
}
