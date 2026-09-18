package com.madp.domain.master.application;

import com.madp.common.api.MasterSnapshotPort;
import com.madp.common.api.dto.SnapshotDigest;
import com.madp.common.event.BomSnapshotEvent;
import com.madp.domain.master.domain.entity.Item;
import com.madp.domain.master.domain.entity.Line;
import com.madp.domain.master.infrastructure.outbox.MasterEventPublisher;
import com.madp.domain.master.infrastructure.persistence.MasterSnapshotQuery;
import com.madp.domain.master.infrastructure.persistence.MasterSnapshotQuery.PlantMonth;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 스냅샷 재발행과 대조. Read-Model의 초기 적재와 drift 복구에 쓴다.
 *
 * <p><b>묶음마다 트랜잭션을 나눈다.</b> 10만 품목을 한 트랜잭션에 담으면 아웃박스 10만
 * 행이 한 커밋에 걸리고, 커밋 뒤 소비자 전달 10만 건이 끝날 때까지 영속성 컨텍스트가
 * 엔티티 10만 개를 쥔다. 1,000건씩 끊으면 중간에 실패해도 앞 묶음은 이미 반영돼 있고,
 * 다시 돌리면 반영된 품목은 같은 버전이라 소비자가 건너뛴다.
 *
 * <p>BOM과 캘린더는 버전 컬럼이 없어 매번 새 스냅샷으로 교체된다. 여러 번 돌려도
 * 결과는 같다 — 현재 상태로 통째 교체이기 때문이다.
 */
@Service
public class MasterSnapshotService implements MasterSnapshotPort {

    private static final Logger log = LoggerFactory.getLogger(MasterSnapshotService.class);

    static final int CHUNK = 1_000;

    private final MasterSnapshotQuery snapshotQuery;
    private final MasterEventPublisher publisher;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public MasterSnapshotService(MasterSnapshotQuery snapshotQuery,
                                 MasterEventPublisher publisher,
                                 PlatformTransactionManager transactionManager,
                                 Clock clock) {
        this.snapshotQuery = snapshotQuery;
        this.publisher = publisher;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Override
    public ReplayResult replayAll() {
        long startedAt = System.currentTimeMillis();
        int items = replayItems();
        int bomParents = replayBoms();
        int calendarMonths = replayCalendars();
        int lines = replayLines();
        long elapsed = System.currentTimeMillis() - startedAt;

        log.info("master snapshot replay done: items={}, bomParents={}, calendarMonths={}, lines={}, {} ms",
                items, bomParents, calendarMonths, lines, elapsed);
        return new ReplayResult(items, bomParents, calendarMonths, lines, elapsed);
    }

    @Override
    public List<SnapshotDigest> digest() {
        return snapshotQuery.digest();
    }

    private int replayItems() {
        int total = 0;
        long after = 0;
        while (true) {
            final long cursor = after;
            List<Long> published = transaction.execute(status -> {
                List<Item> chunk = snapshotQuery.itemsAfter(cursor, CHUNK);
                Instant now = Instant.now(clock);
                chunk.forEach(item -> publisher.publish(MasterSnapshots.item(item, now)));
                return chunk.stream().map(Item::getId).toList();
            });
            if (published == null || published.isEmpty()) {
                return total;
            }
            total += published.size();
            after = published.getLast();
        }
    }

    private int replayBoms() {
        int total = 0;
        long after = 0;
        while (true) {
            final long cursor = after;
            List<Long> parents = transaction.execute(status -> {
                List<Long> chunk = snapshotQuery.bomParentsAfter(cursor, CHUNK);
                Map<Long, List<BomSnapshotEvent.Component>> components =
                        snapshotQuery.activeComponents(chunk);
                Instant now = Instant.now(clock);
                components.forEach((parent, rows) ->
                        publisher.publish(MasterSnapshots.bom(parent, rows, now)));
                return chunk;
            });
            if (parents == null || parents.isEmpty()) {
                return total;
            }
            total += parents.size();
            after = parents.getLast();
        }
    }

    /** 라인은 공장당 수십 개라 한 트랜잭션으로 보낸다. */
    private int replayLines() {
        Integer count = transaction.execute(status -> {
            Instant now = Instant.now(clock);
            List<Line> all = snapshotQuery.allLines();
            all.forEach(line -> publisher.publish(MasterSnapshots.line(line, now)));
            return all.size();
        });
        return count == null ? 0 : count;
    }

    /** 공장·월 수가 수백을 넘지 않아 한 트랜잭션으로 보낸다. */
    private int replayCalendars() {
        Integer count = transaction.execute(status -> {
            List<PlantMonth> months = snapshotQuery.calendarMonths();
            Instant now = Instant.now(clock);
            for (PlantMonth pm : months) {
                publisher.publish(MasterSnapshots.calendar(pm.plantId(), pm.month(),
                        snapshotQuery.calendarDays(pm.plantId(), pm.month()), now));
            }
            return months.size();
        });
        return count == null ? 0 : count;
    }
}
