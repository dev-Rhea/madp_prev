package com.madp.remote.master;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.util.backoff.BackOff;
import org.springframework.util.backoff.ExponentialBackOff;
import org.springframework.util.backoff.FixedBackOff;
import tools.jackson.core.JacksonException;

import java.sql.SQLRecoverableException;
import java.sql.SQLTransientException;

/**
 * 반영에 실패한 master 이벤트를 다시 시도할지, DLT로 보낼지 정한다.
 *
 * <h2>세 갈래</h2>
 * <table>
 *   <tr><th>실패</th><th>처리</th><th>이유</th></tr>
 *   <tr><td>봉투·payload를 읽을 수 없다, 제약 위반</td><td>바로 DLT</td>
 *       <td>몇 번을 다시 해도 결과가 같다. 재시도는 파티션만 세운다</td></tr>
 *   <tr><td>DB에 닿지 못한다</td><td>될 때까지 (1초 → 최대 30초 간격)</td>
 *       <td>DLT로 보내면 장애 동안 들어온 레코드가 <b>전부</b> DLT로 간다. 이 소비자의 결함이
 *       아니니 기다렸다가 이어서 하는 편이 순서도 지키고 손도 덜 간다</td></tr>
 *   <tr><td>그 밖</td><td>1초 간격 세 번, 그다음 DLT</td>
 *       <td>원인을 모른다. 한 레코드가 파티션을 오래 세우지 않게 한다</td></tr>
 * </table>
 *
 * <p>분류는 {@link #classify} 하나에 모았다. spring-kafka의 "재시도 안 함" 목록을 따로 두지
 * 않고 백오프로만 표현한다 — 바로 DLT는 재시도 0회다. 두 곳에 나눠 적으면 어긋난다.
 *
 * <h2>DLT는 소비자 그룹마다 하나</h2>
 * {@code madp-scm.dlt} · {@code madp-production.dlt} · {@code madp-demand.dlt}. 같은 master
 * 레코드도 실패는 그룹마다 따로 일어난다(한 그룹의 테이블 문제일 수 있다). 원래 토픽별로
 * 모으면 재처리할 때 어느 그룹의 것인지 헤더를 뒤져 가려야 한다.
 */
final class DeadLetters {

    enum Decision {
        /** 재시도하지 않고 DLT로 */
        DEAD_LETTER_NOW,
        /** 인프라가 돌아올 때까지 재시도. DLT로 보내지 않는다 */
        RETRY_UNTIL_RECOVERED,
        /** 몇 번 재시도하고 DLT로 */
        RETRY_THEN_DEAD_LETTER
    }

    static final int RETRIES = 3;

    /** 예외의 원인을 따라가는 깊이 상한 — 원인이 순환하는 예외에 대비한다. */
    private static final int MAX_CAUSE_DEPTH = 16;

    private DeadLetters() {
    }

    static String topicOf(String group) {
        return group + ".dlt";
    }

    /** DLT 재처리가 어디까지 했는지 커밋해 두는 그룹. */
    static String replayGroupOf(String group) {
        return group + ".dlt-replay";
    }

    /**
     * 원인 사슬을 바깥부터 따라가며 처음 걸리는 것으로 정한다. 리스너 예외는 spring-kafka가
     * 한 겹 감싸서 넘기므로 바깥 예외만 봐서는 알 수 없다.
     */
    static Decision classify(Throwable e) {
        Throwable t = e;
        for (int depth = 0; t != null && depth < MAX_CAUSE_DEPTH; depth++, t = t.getCause()) {
            if (t instanceof JacksonException || t instanceof DataIntegrityViolationException) {
                return Decision.DEAD_LETTER_NOW;
            }
            if (t instanceof TransientDataAccessException
                    || t instanceof DataAccessResourceFailureException
                    || t instanceof CannotCreateTransactionException
                    || t instanceof SQLTransientException
                    || t instanceof SQLRecoverableException) {
                return Decision.RETRY_UNTIL_RECOVERED;
            }
        }
        return Decision.RETRY_THEN_DEAD_LETTER;
    }

    /**
     * @param recoverer     재시도가 끝난 레코드를 받는 쪽 — 운영에서는 DLT 발행
     * @param retryInterval "그 밖" 실패의 재시도 간격(ms)
     */
    static DefaultErrorHandler errorHandler(ConsumerRecordRecoverer recoverer, long retryInterval) {
        DefaultErrorHandler handler =
                new DefaultErrorHandler(recoverer, new FixedBackOff(retryInterval, RETRIES));
        handler.setBackOffFunction((record, e) -> switch (classify(e)) {
            case DEAD_LETTER_NOW -> new FixedBackOff(0, 0);
            case RETRY_UNTIL_RECOVERED -> untilRecovered();
            case RETRY_THEN_DEAD_LETTER -> null; // 위의 기본 백오프
        });
        return handler;
    }

    /**
     * 최대 간격 30초는 {@code max.poll.interval.ms}(5분)보다 충분히 짧아야 한다. 백오프 동안
     * 소비자 스레드가 poll을 부르지 못하고, 그 한도를 넘기면 그룹에서 쫓겨나 재조정이 일어난다.
     */
    static BackOff untilRecovered() {
        ExponentialBackOff backOff = new ExponentialBackOff(1_000L, 2.0);
        backOff.setMaxInterval(30_000L);
        return backOff;
    }
}
