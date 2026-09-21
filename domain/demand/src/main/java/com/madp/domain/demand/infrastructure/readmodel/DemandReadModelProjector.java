package com.madp.domain.demand.infrastructure.readmodel;

import com.madp.common.event.ItemSnapshotEvent;
import com.madp.common.jpa.inbox.EventConsumerGuard.Outcome;
import com.madp.common.jpa.inbox.EventEnvelope;
import com.madp.domain.demand.infrastructure.inbox.DemandEventGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.ObjectMapper;

/**
 * master 품목 스냅샷 → {@code demand_db.rm_item}.
 *
 * <p>scm · production의 프로젝터와 같은 방식이다. 같은 프로세스의 봉투는 커밋 뒤 {@link #on}으로,
 * master가 떨어져 있으면 Kafka 소비자가 {@link #project}로 넘긴다. demand가 구독하는 것은
 * 품목 하나뿐이다.
 */
@Component
public class DemandReadModelProjector {

    private static final Logger log = LoggerFactory.getLogger(DemandReadModelProjector.class);

    private final DemandEventGuard guard;
    private final DemandReadModelStore store;
    private final ObjectMapper objectMapper;

    public DemandReadModelProjector(DemandEventGuard guard, DemandReadModelStore store,
                                    ObjectMapper objectMapper) {
        this.guard = guard;
        this.store = store;
        this.objectMapper = objectMapper;
    }

    /** 같은 프로세스 경로. 실패를 삼키고 남긴다 — 발행 측은 이미 커밋했다. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(EventEnvelope envelope) {
        try {
            project(envelope);
        } catch (RuntimeException e) {
            log.error("demand read model projection failed: eventId={}, type={}, {}:{}",
                    envelope.eventId(), envelope.eventType(),
                    envelope.aggregateType(), envelope.aggregateId(), e);
        }
    }

    /** @return 구독하지 않는 이벤트면 null. 실패는 올린다 — Kafka 소비자가 재시도한다 */
    public Outcome project(EventEnvelope envelope) {
        if (!ItemSnapshotEvent.TYPE.equals(envelope.eventType())) {
            return null;
        }
        return guard.handle(envelope, store::itemVersion,
                e -> store.upsertItem(objectMapper.readValue(e.payload(), ItemSnapshotEvent.class)));
    }
}
