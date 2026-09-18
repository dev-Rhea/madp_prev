package com.madp.domain.production.infrastructure.outbox;

import com.madp.common.event.DomainEvent;
import com.madp.common.jpa.outbox.OutboxRecord;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Read-Model로 가는 스냅샷 이벤트 발행. master의 {@code MasterEventPublisher}와 같다.
 *
 * <p>아웃박스에 쓰고, 같은 행을 봉투로 만들어 같은 프로세스의 소비자에게 넘긴다. 도메인
 * 이벤트 객체는 내보내지 않는다 — 스냅샷은 상태이지 사건이 아니라서, 재동기화 때 다시
 * 보내도 누구도 반응하지 않아야 한다.
 */
@Component
public class ProductionEventPublisher {

    private final ProductionOutbox outbox;
    private final ApplicationEventPublisher eventPublisher;

    public ProductionEventPublisher(ProductionOutbox outbox,
                                    ApplicationEventPublisher eventPublisher) {
        this.outbox = outbox;
        this.eventPublisher = eventPublisher;
    }

    /** 호출하는 트랜잭션 안에서 불러야 한다 — 아웃박스 기록이 트랜잭션을 요구한다. */
    public OutboxRecord publish(DomainEvent event) {
        OutboxRecord record = outbox.append(event);
        eventPublisher.publishEvent(record.toEnvelope());
        return record;
    }
}
