package com.madp.masterservice;

import com.madp.common.jpa.inbox.EventEnvelope;
import com.madp.common.jpa.outbox.OutboxRelay;
import com.madp.masterservice.MasterServiceConfig.RelayScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("릴레이 깨우기 — 커밋 직후 돌리되 겹치지 않는다")
class RelaySchedulerTest {

    private static final EventEnvelope COMMITTED = new EventEnvelope(UUID.randomUUID(),
            "ItemSnapshot", "master.item.snapshot", "item", 1001L, 1L, "{}", null, Instant.now());

    private RelayScheduler scheduler;

    @AfterEach
    void close() {
        if (scheduler != null) {
            scheduler.close();
        }
    }

    @Test
    @DisplayName("커밋 이벤트가 오면 폴링을 기다리지 않고 릴레이를 돌린다")
    void kickDrainsRightAway() {
        OutboxRelay relay = mock(OutboxRelay.class);
        scheduler = new RelayScheduler(relay, true);

        scheduler.onCommitted(COMMITTED);

        verify(relay, timeout(1_000)).drain();
    }

    @Test
    @DisplayName("끄면 폴링만 한다")
    void disabledKickDoesNothing() throws InterruptedException {
        OutboxRelay relay = mock(OutboxRelay.class);
        scheduler = new RelayScheduler(relay, false);

        scheduler.onCommitted(COMMITTED);
        Thread.sleep(200);

        verify(relay, never()).drain();
    }

    @Test
    @DisplayName("★ 도는 동안 몰린 커밋은 한 번의 깨우기로 합쳐지고, 폴링과 겹치지 않는다")
    void kicksCoalesceAndNeverOverlap() throws InterruptedException {
        OutboxRelay relay = mock(OutboxRelay.class);
        CountDownLatch firstDrainStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger running = new AtomicInteger();
        AtomicInteger maxRunning = new AtomicInteger();
        AtomicInteger drains = new AtomicInteger();
        when(relay.drain()).thenAnswer(invocation -> {
            maxRunning.accumulateAndGet(running.incrementAndGet(), Math::max);
            if (drains.incrementAndGet() == 1) {
                firstDrainStarted.countDown();
                release.await(2, TimeUnit.SECONDS);
            }
            running.decrementAndGet();
            return 0;
        });
        scheduler = new RelayScheduler(relay, true);

        scheduler.onCommitted(COMMITTED);
        assertThat(firstDrainStarted.await(1, TimeUnit.SECONDS)).isTrue();

        // 첫 회차가 도는 동안 커밋 100건과 폴링 1회
        for (int i = 0; i < 100; i++) {
            scheduler.onCommitted(COMMITTED);
        }
        Thread poll = Thread.ofPlatform().start(scheduler::relay);
        Thread.sleep(100);
        release.countDown();
        poll.join(2_000);
        Thread.sleep(200);

        assertThat(maxRunning.get()).as("두 회차가 겹치면 SKIP LOCKED가 순서를 뒤집는다").isEqualTo(1);
        assertThat(drains.get()).as("첫 회차 + 폴링 + 합쳐진 깨우기 하나").isEqualTo(3);
    }
}
