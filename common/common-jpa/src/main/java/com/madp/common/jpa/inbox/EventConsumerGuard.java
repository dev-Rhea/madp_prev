package com.madp.common.jpa.inbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * 소비자 2단 방어. 스키마 하나에 하나씩 둔다.
 *
 * <h2>두 가지를 다 막는 이유</h2>
 * 둘은 다른 문제다.
 * <ul>
 *   <li><b>중복</b> — 브로커는 at-least-once다. 같은 이벤트가 두 번 온다.
 *       {@code processed_event}의 {@code event_id}로 막는다</li>
 *   <li><b>순서 역전</b> — 늦게 도착한 낡은 이벤트가 최신 상태를 덮는다. 이건 서로 다른
 *       이벤트라 중복 판정으로는 안 걸린다. Read-Model의 {@code version}과 비교해 막는다</li>
 * </ul>
 *
 * <h2>세 단계가 한 트랜잭션이다</h2>
 * 기록 → 버전 비교 → 반영이 함께 커밋되거나 함께 롤백된다. 기록만 커밋되고 반영이
 * 실패하면 <b>그 이벤트는 영구 유실된다</b> — 재전달돼도 이미 처리했다고 판정해 건너뛴다.
 * 반영이 예외를 던지면 기록도 되돌아가고, 재전달된 이벤트가 처음처럼 처리된다.
 *
 * <p>호출자의 트랜잭션이 있으면 거기에 합류하고, 없으면 여기서 연다. 브로커 리스너는
 * 보통 트랜잭션 없이 부르므로 후자가 기본 경로다.
 *
 * <h2>낡은 이벤트도 기록한다</h2>
 * 순서 역전으로 버린 이벤트도 {@code processed_event}에 남는다. 다시 와도 여전히 낡았으므로
 * 버전을 또 비교할 이유가 없다.
 */
public class EventConsumerGuard {

    private static final Logger log = LoggerFactory.getLogger(EventConsumerGuard.class);

    /** 처리 결과. 호출자가 로그나 지표에 쓴다. */
    public enum Outcome {
        /** 처음 본 이벤트이고 반영했다 */
        APPLIED,
        /** 이미 처리한 이벤트다. 아무것도 바꾸지 않았다 */
        DUPLICATE,
        /** 같은 애그리거트의 더 새로운 상태가 이미 반영돼 있다. 반영하지 않았다 */
        STALE
    }

    /**
     * Read-Model이 반영해 둔 애그리거트 버전.
     *
     * <p>한 번도 반영한 적이 없으면 null을 돌려준다.
     */
    @FunctionalInterface
    public interface CurrentVersion {
        Long of(long aggregateId);
    }

    private final ProcessedEventLog processedEvents;

    public EventConsumerGuard(JdbcTemplate jdbcTemplate, String schema) {
        this(new JdbcProcessedEventLog(jdbcTemplate, schema));
    }

    EventConsumerGuard(ProcessedEventLog processedEvents) {
        this.processedEvents = Objects.requireNonNull(processedEvents,
                "processedEvents must not be null");
    }

    /**
     * @param currentVersion Read-Model의 현재 버전 조회
     * @param apply          반영. 예외를 던지면 처리 기록까지 롤백된다
     */
    @Transactional
    public Outcome handle(EventEnvelope envelope,
                          CurrentVersion currentVersion,
                          Consumer<EventEnvelope> apply) {
        Objects.requireNonNull(envelope, "envelope must not be null");
        Objects.requireNonNull(currentVersion, "currentVersion must not be null");
        Objects.requireNonNull(apply, "apply must not be null");

        if (!processedEvents.markProcessed(envelope)) {
            log.debug("duplicate event skipped: eventId={}, type={}",
                    envelope.eventId(), envelope.eventType());
            return Outcome.DUPLICATE;
        }

        if (isStale(envelope, currentVersion.of(envelope.aggregateId()))) {
            log.info("stale event skipped: eventId={}, {}:{} v{}",
                    envelope.eventId(), envelope.aggregateType(),
                    envelope.aggregateId(), envelope.version());
            return Outcome.STALE;
        }

        apply.accept(envelope);
        return Outcome.APPLIED;
    }

    /**
     * 같은 버전도 낡은 것으로 본다 — 이미 반영한 상태를 다시 쓸 이유가 없다.
     *
     * <p>이벤트에 버전이 없으면 판정할 근거가 없으므로 낡지 않은 것으로 본다. 그런 이벤트의
     * 반영은 순서와 무관하게 결과가 같아야 한다 — 스냅샷 통째 교체가 그 조건을 만든다.
     */
    private static boolean isStale(EventEnvelope envelope, Long current) {
        return current != null
                && envelope.version() != null
                && current >= envelope.version();
    }
}
