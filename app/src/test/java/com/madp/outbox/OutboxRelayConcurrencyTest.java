package com.madp.outbox;

import com.madp.common.jpa.outbox.OutboxRelay;
import com.madp.support.IntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 릴레이 인스턴스가 둘일 때의 순서. master-service를 여러 대 띄우면 인스턴스마다 릴레이가
 * 돈다 — 같은 아웃박스를 두 릴레이가 동시에 비워도 {@code outbox_id} 순서대로 나가야 한다.
 */
@DisplayName("아웃박스 릴레이 — 인스턴스가 둘이어도 한 번에 하나, outbox_id 순서")
class OutboxRelayConcurrencyTest extends IntegrationTestSupport {

    private static final int ROWS = 60;
    private static final int BATCH = 10;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final List<Long> sent = Collections.synchronizedList(new ArrayList<>());
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger maxInFlight = new AtomicInteger();

    @BeforeEach
    @AfterEach
    void clean() {
        jdbc.execute("TRUNCATE master_db.outbox_event");
    }

    /** 같은 품목의 스냅샷 60건. 순서가 뒤집히면 소비자가 낡은 상태로 덮는다. */
    private List<UUID> append() {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < ROWS; i++) {
            UUID eventId = UUID.randomUUID();
            ids.add(eventId);
            jdbc.update("""
                    INSERT INTO master_db.outbox_event (event_id, event_type, topic, partition_key,
                        aggregate_type, aggregate_id, version, payload, occurred_at)
                    VALUES (?, 'ItemSnapshot', 'master.item.snapshot', 'item:1', 'item', 1, ?,
                        '{}'::jsonb, now())
                    """, eventId, (long) i);
        }
        return ids;
    }

    private OutboxRelay relay() {
        return new OutboxRelay(jdbc, new TransactionTemplate(transactionManager), "master_db",
                (envelope, key) -> {
                    maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
                    try {
                        Thread.sleep(5); // 브로커 왕복 — 그동안 다른 릴레이가 끼어들 틈
                        sent.add(envelope.version());
                    } finally {
                        inFlight.decrementAndGet();
                    }
                },
                BATCH);
    }

    @Test
    @DisplayName("★ 두 릴레이가 동시에 비워도 전송이 겹치지 않고 outbox_id 순서 그대로 나간다")
    void twoRelaysKeepOrder() throws InterruptedException {
        append();
        OutboxRelay a = relay();
        OutboxRelay b = relay();
        CountDownLatch start = new CountDownLatch(1);

        List<Thread> threads = new ArrayList<>();
        for (OutboxRelay relay : List.of(a, b)) {
            threads.add(Thread.ofPlatform().start(() -> {
                try {
                    start.await();
                    // 폴링을 흉내 낸다 — 비었다고 볼 때까지 몇 번이고 다시 돈다
                    for (int round = 0; round < 50 && unpublished() > 0; round++) {
                        relay.drain();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
        }
        start.countDown();
        for (Thread t : threads) {
            t.join(30_000);
        }

        assertThat(unpublished()).isZero();
        assertThat(maxInFlight.get()).as("두 릴레이의 묶음이 겹쳤다").isEqualTo(1);
        List<Long> expected = new ArrayList<>();
        for (long v = 0; v < ROWS; v++) {
            expected.add(v);
        }
        assertThat(sent).as("같은 품목의 이벤트가 뒤집혀 나갔다").containsExactlyElementsOf(expected);
    }

    @Test
    @DisplayName("다른 릴레이가 돌고 있으면 기다리지 않고 0을 돌려준다")
    void busyRelayReturnsImmediately() throws InterruptedException {
        append();
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        OutboxRelay slow = new OutboxRelay(jdbc, new TransactionTemplate(transactionManager),
                "master_db", (envelope, key) -> {
                    holding.countDown();
                    release.await();
                }, BATCH);

        Thread first = Thread.ofPlatform().start(slow::relayOnce);
        holding.await();
        long started = System.nanoTime();
        int relayed = relay().relayOnce();
        long waitedMs = (System.nanoTime() - started) / 1_000_000;
        release.countDown();
        first.join(10_000);

        assertThat(relayed).isZero();
        assertThat(waitedMs).as("앞 릴레이가 끝나기를 기다리면 폴링 스레드가 묶인다").isLessThan(1_000);
    }

    private int unpublished() {
        Integer n = jdbc.queryForObject(
                "SELECT count(*) FROM master_db.outbox_event WHERE published_at IS NULL", Integer.class);
        return n == null ? 0 : n;
    }
}
