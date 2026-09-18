package com.madp.domain.master.infrastructure.outbox;

import com.madp.common.event.DomainEvent;
import com.madp.common.jpa.outbox.OutboxRecord;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Read-Model로 가는 스냅샷 이벤트 발행.
 *
 * <p>아웃박스에 쓰고, 같은 행을 봉투로 만들어 같은 프로세스의 소비자에게도 넘긴다.
 * 소비자는 도메인 객체가 아니라 <b>브로커가 전달할 것과 같은 봉투</b>를 받는다 — 같은
 * {@code eventId}, 같은 JSON payload. 그래야 Kafka 릴레이가 붙어도 소비자 코드가 그대로다.
 *
 * <p>전달은 커밋 뒤다. 소비자가 {@code @TransactionalEventListener}로 받으므로 이 트랜잭션이
 * 롤백되면 봉투도 사라진다. 커밋 뒤 소비자가 실패하면 그 이벤트는 모놀리식 안에서는
 * 다시 오지 않는다 — 아웃박스 행이 남아 있으므로 릴레이가 붙으면 재전달되고, 그 전까지는
 * 재동기화가 메운다.
 */
@Component
public class MasterEventPublisher {

    private final MasterOutbox outbox;
    private final ApplicationEventPublisher eventPublisher;

    public MasterEventPublisher(MasterOutbox outbox, ApplicationEventPublisher eventPublisher) {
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
