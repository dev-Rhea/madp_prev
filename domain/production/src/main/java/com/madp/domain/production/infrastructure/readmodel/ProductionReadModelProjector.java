package com.madp.domain.production.infrastructure.readmodel;

import com.madp.common.event.CalendarSnapshotEvent;
import com.madp.common.event.ItemSnapshotEvent;
import com.madp.common.event.LineSnapshotEvent;
import com.madp.common.jpa.inbox.EventConsumerGuard.Outcome;
import com.madp.common.jpa.inbox.EventEnvelope;
import com.madp.domain.production.infrastructure.inbox.ProductionEventGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.ObjectMapper;

/**
 * master 스냅샷 → production Read-Model.
 *
 * <table>
 *   <tr><td>{@code master.item.snapshot}</td><td>{@code rm_item} upsert</td></tr>
 *   <tr><td>{@code master.line.snapshot}</td><td>{@code rm_line} upsert</td></tr>
 *   <tr><td>{@code master.calendar.snapshot}</td><td>{@code rm_calendar_day} 공장·월 단위 교체</td></tr>
 * </table>
 *
 * <p>scm의 {@code ReadModelProjector}와 같은 방식이다. 같은 프로세스의 봉투는 커밋 뒤
 * {@link #on}으로, master가 떨어져 있으면 Kafka 소비자가 {@link #project}로 넘긴다. 중복과
 * 순서 역전은 {@link ProductionEventGuard}가 막는다 — scm과 따로 {@code production_db.processed_event}에
 * 기록하므로 같은 이벤트를 두 서비스가 각자 한 번씩 반영한다.
 */
@Component
public class ProductionReadModelProjector {

    private static final Logger log = LoggerFactory.getLogger(ProductionReadModelProjector.class);

    private final ProductionEventGuard guard;
    private final ProductionReadModelStore store;
    private final ObjectMapper objectMapper;

    public ProductionReadModelProjector(ProductionEventGuard guard, ProductionReadModelStore store,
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
            log.error("production read model projection failed: eventId={}, type={}, {}:{}",
                    envelope.eventId(), envelope.eventType(),
                    envelope.aggregateType(), envelope.aggregateId(), e);
        }
    }

    /** @return 구독하지 않는 이벤트면 null. 실패는 올린다 — Kafka 소비자가 재시도한다 */
    public Outcome project(EventEnvelope envelope) {
        return switch (envelope.eventType()) {
            case ItemSnapshotEvent.TYPE -> guard.handle(envelope, store::itemVersion,
                    e -> store.upsertItem(read(e, ItemSnapshotEvent.class)));
            case LineSnapshotEvent.TYPE -> guard.handle(envelope, store::lineVersion,
                    e -> store.upsertLine(read(e, LineSnapshotEvent.class)));
            case CalendarSnapshotEvent.TYPE -> guard.handle(envelope, store::calendarVersion,
                    e -> store.replaceCalendarMonth(read(e, CalendarSnapshotEvent.class)));
            default -> null;
        };
    }

    private <T> T read(EventEnvelope envelope, Class<T> type) {
        return objectMapper.readValue(envelope.payload(), type);
    }
}
