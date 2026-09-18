package com.madp.inbox;

import com.madp.common.jpa.inbox.EventConsumerGuard.Outcome;
import com.madp.common.jpa.inbox.EventEnvelope;
import com.madp.domain.scm.infrastructure.inbox.ScmEventGuard;
import com.madp.support.IntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 소비자 2단 방어 — 실제 PostgreSQL.
 *
 * <p>단위 테스트는 판정 순서만 본다. 여기서 확인하는 것은 DB가 있어야 드러나는 셋이다.
 * <ol>
 *   <li>{@code ON CONFLICT DO NOTHING}이 중복을 예외 없이 0행으로 알려 주는가</li>
 *   <li>반영이 실패하면 처리 기록까지 롤백되어, <b>재전달된 이벤트가 유실되지 않는가</b></li>
 *   <li>같은 이벤트가 동시에 와도 한쪽만 반영되는가</li>
 * </ol>
 *
 * <p>Read-Model은 아직 없다(MSA ③). 테스트가 만든 임시 테이블을 대신 쓴다.
 */
@DisplayName("EventConsumerGuard — 실제 PostgreSQL")
class EventConsumerGuardIntegrationTest extends IntegrationTestSupport {

    private static final Instant AT = Instant.parse("2026-09-18T01:00:00Z");

    @Autowired
    private ScmEventGuard guard;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void createReadModel() {
        jdbc.execute("""
                CREATE TABLE scm_db.it_guard_rm (
                    aggregate_id  BIGINT PRIMARY KEY,
                    version       BIGINT NOT NULL,
                    applied_count INT    NOT NULL)
                """);
        jdbc.execute("TRUNCATE scm_db.processed_event");
    }

    @AfterEach
    void dropReadModel() {
        jdbc.execute("DROP TABLE IF EXISTS scm_db.it_guard_rm");
        jdbc.execute("TRUNCATE scm_db.processed_event");
    }

    private static EventEnvelope event(long aggregateId, long version) {
        return new EventEnvelope(UUID.randomUUID(), "master.item.changed", "master.item.changed",
                "item", aggregateId, version, "{}", null, AT);
    }

    private Long currentVersion(long aggregateId) {
        return jdbc.query("SELECT version FROM scm_db.it_guard_rm WHERE aggregate_id = ?",
                rs -> rs.next() ? rs.getLong(1) : null, aggregateId);
    }

    private final Consumer<EventEnvelope> upsert = e -> jdbc.update("""
            INSERT INTO scm_db.it_guard_rm (aggregate_id, version, applied_count) VALUES (?, ?, 1)
            ON CONFLICT (aggregate_id)
            DO UPDATE SET version = EXCLUDED.version,
                          applied_count = scm_db.it_guard_rm.applied_count + 1
            """, e.aggregateId(), e.version());

    private Outcome handle(EventEnvelope envelope) {
        return guard.handle(envelope, this::currentVersion, upsert);
    }

    private int appliedCount(long aggregateId) {
        return jdbc.queryForObject(
                "SELECT applied_count FROM scm_db.it_guard_rm WHERE aggregate_id = ?",
                Integer.class, aggregateId);
    }

    private int processedRows(UUID eventId) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM scm_db.processed_event WHERE event_id = ?",
                Integer.class, eventId);
    }

    @Test
    @DisplayName("★ 같은 이벤트를 두 번 넣어도 Read-Model에는 한 번 반영된다")
    void idempotent() {
        EventEnvelope envelope = event(1001L, 1L);

        assertThat(handle(envelope)).isEqualTo(Outcome.APPLIED);
        assertThat(handle(envelope)).isEqualTo(Outcome.DUPLICATE);

        assertThat(appliedCount(1001L)).isEqualTo(1);
        assertThat(processedRows(envelope.eventId())).isEqualTo(1);
    }

    @Test
    @DisplayName("★ 반영이 실패하면 처리 기록도 남지 않는다 — 재전달이 처음처럼 반영된다")
    void failedApplyDoesNotLoseTheEvent() {
        EventEnvelope envelope = event(1001L, 1L);

        assertThatThrownBy(() -> guard.handle(envelope, this::currentVersion, e -> {
            upsert.accept(e);
            throw new IllegalStateException("read model write failed");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(processedRows(envelope.eventId()))
                .as("기록이 커밋됐다면 재전달이 중복으로 버려져 이벤트가 유실된다")
                .isZero();
        assertThat(currentVersion(1001L)).isNull();

        assertThat(handle(envelope)).isEqualTo(Outcome.APPLIED);
        assertThat(appliedCount(1001L)).isEqualTo(1);
    }

    @Test
    @DisplayName("늦게 온 낡은 이벤트는 최신 상태를 덮지 않는다")
    void staleEventDoesNotOverwrite() {
        assertThat(handle(event(1001L, 3L))).isEqualTo(Outcome.APPLIED);
        assertThat(handle(event(1001L, 2L))).isEqualTo(Outcome.STALE);

        assertThat(currentVersion(1001L)).isEqualTo(3L);
        assertThat(appliedCount(1001L)).isEqualTo(1);
    }

    @Test
    @DisplayName("같은 이벤트가 동시에 와도 한쪽만 반영한다 — 뒤의 것은 앞의 커밋을 기다린 뒤 0행을 받는다")
    void concurrentDeliveryAppliesOnce() throws Exception {
        EventEnvelope envelope = event(1001L, 1L);
        CountDownLatch firstInside = new CountDownLatch(1);

        CompletableFuture<Outcome> first = CompletableFuture.supplyAsync(() ->
                guard.handle(envelope, this::currentVersion, e -> {
                    upsert.accept(e);
                    firstInside.countDown();
                    sleep(500);   // 기록을 넣은 채로 트랜잭션을 열어 둔다
                }));

        assertThat(firstInside.await(10, TimeUnit.SECONDS)).isTrue();
        long startedAt = System.nanoTime();
        Outcome second = handle(envelope);
        long waitedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);

        assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(Outcome.APPLIED);
        assertThat(second).isEqualTo(Outcome.DUPLICATE);
        assertThat(appliedCount(1001L)).isEqualTo(1);
        assertThat(waitedMillis)
                .as("PK 잠금 때문에 앞 트랜잭션이 끝날 때까지 기다렸다")
                .isGreaterThan(200);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
