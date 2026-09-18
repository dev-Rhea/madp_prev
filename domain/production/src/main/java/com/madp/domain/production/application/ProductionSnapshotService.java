package com.madp.domain.production.application;

import com.madp.common.api.ProductionSnapshotPort;
import com.madp.common.api.dto.SnapshotDigest;
import com.madp.domain.production.domain.entity.ProductionPlan;
import com.madp.domain.production.infrastructure.outbox.ProductionEventPublisher;
import com.madp.domain.production.infrastructure.persistence.ProductionSnapshotQuery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * 확정 생산계획 스냅샷 재발행과 대조.
 *
 * <p>SQL로 확정한 계획(성능 측정용 시드처럼)은 확정 이벤트가 없어 scm Read-Model에 없다.
 * 재발행이 그것을 메운다. 확정 이벤트가 아니라 스냅샷을 보내므로 MRP가 다시 뜨지 않는다.
 *
 * <p>{@code MasterSnapshotService}와 같은 이유로 1,000건씩 트랜잭션을 나눈다.
 */
@Service
public class ProductionSnapshotService implements ProductionSnapshotPort {

    private static final Logger log = LoggerFactory.getLogger(ProductionSnapshotService.class);

    static final int CHUNK = 1_000;

    private final ProductionSnapshotQuery snapshotQuery;
    private final ProductionEventPublisher publisher;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public ProductionSnapshotService(ProductionSnapshotQuery snapshotQuery,
                                     ProductionEventPublisher publisher,
                                     PlatformTransactionManager transactionManager,
                                     Clock clock) {
        this.snapshotQuery = snapshotQuery;
        this.publisher = publisher;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Override
    public int replayConfirmedPlans() {
        long startedAt = System.currentTimeMillis();
        int total = 0;
        long after = 0;
        while (true) {
            final long cursor = after;
            List<Long> published = transaction.execute(status -> {
                List<ProductionPlan> chunk = snapshotQuery.confirmedAfter(cursor, CHUNK);
                Instant now = Instant.now(clock);
                chunk.forEach(plan -> publisher.publish(ProductionSnapshots.plan(plan, now)));
                return chunk.stream().map(ProductionPlan::getId).toList();
            });
            if (published == null || published.isEmpty()) {
                break;
            }
            total += published.size();
            after = published.getLast();
        }
        log.info("production snapshot replay done: plans={}, {} ms",
                total, System.currentTimeMillis() - startedAt);
        return total;
    }

    @Override
    public List<SnapshotDigest> digest() {
        return List.of(snapshotQuery.digest());
    }
}
