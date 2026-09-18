package com.madp.common.jpa.inbox;

/**
 * 처리한 이벤트 기록. {@link EventConsumerGuard}의 첫 번째 방어선이다.
 *
 * <p>인터페이스로 뺀 이유는 판정 순서를 DB 없이 검증하기 위해서다. 구현은
 * {@link JdbcProcessedEventLog} 하나뿐이다.
 */
interface ProcessedEventLog {

    /**
     * 처리했다고 기록한다.
     *
     * @return 처음 보는 이벤트면 true. 이미 기록된 이벤트면 false이고 아무것도 바꾸지 않는다
     */
    boolean markProcessed(EventEnvelope envelope);
}
