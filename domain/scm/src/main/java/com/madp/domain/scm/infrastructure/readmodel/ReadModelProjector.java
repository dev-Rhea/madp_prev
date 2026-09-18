package com.madp.domain.scm.infrastructure.readmodel;

import com.madp.common.event.BomChangedEvent;
import com.madp.common.event.BomSnapshotEvent;
import com.madp.common.event.CalendarSnapshotEvent;
import com.madp.common.event.ItemSnapshotEvent;
import com.madp.common.event.ProductionPlanSnapshotEvent;
import com.madp.common.jpa.inbox.EventConsumerGuard.Outcome;
import com.madp.common.jpa.inbox.EventEnvelope;
import com.madp.domain.scm.application.LlcRecalculationService;
import com.madp.domain.scm.infrastructure.inbox.ScmEventGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.ObjectMapper;

/**
 * 스냅샷 이벤트 → scm Read-Model.
 *
 * <table>
 *   <tr><td>{@code master.item.snapshot}</td><td>{@code rm_item} upsert</td></tr>
 *   <tr><td>{@code master.bom.snapshot}</td><td>{@code rm_bom} 상위 품목 단위 교체</td></tr>
 *   <tr><td>{@code master.calendar.snapshot}</td><td>{@code rm_calendar_day} 공장·월 단위 교체</td></tr>
 *   <tr><td>{@code production.plan.snapshot}</td><td>{@code rm_production_plan} upsert</td></tr>
 * </table>
 *
 * <p><b>도메인 객체가 아니라 봉투를 받는다.</b> payload JSON을 직접 읽는다 — 브로커가
 * 붙으면 받는 것이 바로 이것이고, 그때 바뀌는 것은 이 메서드를 부르는 쪽뿐이다.
 *
 * <p>중복과 순서 역전은 {@link ScmEventGuard}가 막는다. 기록·버전 비교·반영이 한
 * 트랜잭션이므로 반영이 실패하면 기록도 남지 않는다.
 *
 * <h2>{@code NOT_SUPPORTED}인 이유</h2>
 * 커밋 뒤라도 발행한 트랜잭션의 자원은 아직 묶여 있다. 그대로 부르면 가드의 트랜잭션이
 * 끝난 트랜잭션에 합류하려 한다 — {@code ProductionPlanConfirmedListener}에서 실제로 겪은
 * 문제다. 트랜잭션 없는 상태로 들어가 가드가 새로 열게 한다.
 *
 * <h2>실패를 삼키는 이유</h2>
 * 발행 측은 이미 커밋했다. 여기서 던져도 되돌릴 것이 없고 호출자에게는 정체 모를 실패로만
 * 보인다. 이벤트 ID와 함께 남기고, 복구는 재동기화가 한다.
 */
@Component
public class ReadModelProjector {

    private static final Logger log = LoggerFactory.getLogger(ReadModelProjector.class);

    private final ScmEventGuard guard;
    private final ReadModelStore store;
    private final ObjectMapper objectMapper;
    private final LlcRecalculationService llcService;

    public ReadModelProjector(ScmEventGuard guard, ReadModelStore store,
                              ObjectMapper objectMapper, LlcRecalculationService llcService) {
        this.guard = guard;
        this.store = store;
        this.objectMapper = objectMapper;
        this.llcService = llcService;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(EventEnvelope envelope) {
        try {
            Outcome outcome = project(envelope);
            if (outcome != null) {
                log.debug("{} {}:{} -> {}", envelope.eventType(), envelope.aggregateType(),
                        envelope.aggregateId(), outcome);
            }
        } catch (RuntimeException e) {
            log.error("read model projection failed: eventId={}, type={}, {}:{}",
                    envelope.eventId(), envelope.eventType(),
                    envelope.aggregateType(), envelope.aggregateId(), e);
        }
    }

    /**
     * 봉투 하나를 반영한다. 같은 프로세스의 봉투는 {@link #on}이, 브로커에서 온 봉투는 Kafka
     * 소비자가 부른다 — 실패는 그대로 올려 소비자가 재시도하게 한다.
     *
     * <p>{@code master.bom.changed}는 Read-Model이 아니라 LLC 표시다. master가 같은 프로세스에
     * 있을 때는 도메인 이벤트로 바로 전달되므로 봉투로 오지 않고, 떨어져 있을 때만 여기로 온다.
     *
     * @return 구독하지 않는 이벤트면 null
     */
    public Outcome project(EventEnvelope envelope) {
        return switch (envelope.eventType()) {
            case ItemSnapshotEvent.TYPE -> guard.handle(envelope, store::itemVersion,
                    e -> store.upsertItem(read(e, ItemSnapshotEvent.class)));
            case BomSnapshotEvent.TYPE -> guard.handle(envelope, store::bomVersion,
                    e -> store.replaceBom(read(e, BomSnapshotEvent.class)));
            case CalendarSnapshotEvent.TYPE -> guard.handle(envelope, store::calendarVersion,
                    e -> store.replaceCalendarMonth(read(e, CalendarSnapshotEvent.class)));
            case ProductionPlanSnapshotEvent.TYPE -> guard.handle(envelope, store::planVersion,
                    e -> store.upsertPlan(read(e, ProductionPlanSnapshotEvent.class)));
            case BomChangedEvent.TYPE -> guard.handle(envelope, id -> null,
                    e -> llcService.markDirty(read(e, BomChangedEvent.class)));
            default -> null;
        };
    }

    private <T> T read(EventEnvelope envelope, Class<T> type) {
        return objectMapper.readValue(envelope.payload(), type);
    }
}
