package com.madp.remote.master;

import com.madp.remote.master.DeadLetters.Decision;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.transaction.CannotCreateTransactionException;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.databind.ObjectMapper;

import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@DisplayName("DLT 분류 — 다시 해도 같은 실패인가, 기다리면 되는 실패인가")
class DeadLettersTest {

    /** spring-kafka는 리스너 예외를 이렇게 한 겹 감싸서 넘긴다. */
    private static Exception fromListener(Throwable cause) {
        return new ListenerExecutionFailedException("listener failed", cause);
    }

    @Test
    @DisplayName("읽을 수 없는 봉투는 재시도 없이 DLT")
    void unreadableGoesStraightToDlt() {
        Throwable parse = catchThrowable(() -> new ObjectMapper().readTree("{not json"));
        assertThat(parse).isInstanceOf(StreamReadException.class);

        assertThat(DeadLetters.classify(fromListener(parse))).isEqualTo(Decision.DEAD_LETTER_NOW);
    }

    @Test
    @DisplayName("제약 위반은 재시도 없이 DLT")
    void constraintViolationGoesStraightToDlt() {
        assertThat(DeadLetters.classify(fromListener(
                new DataIntegrityViolationException("null value in column \"item_code\""))))
                .isEqualTo(Decision.DEAD_LETTER_NOW);
    }

    @Test
    @DisplayName("★ DB에 닿지 못하면 DLT로 보내지 않고 돌아올 때까지 재시도")
    void databaseOutageWaits() {
        assertThat(DeadLetters.classify(fromListener(new CannotCreateTransactionException(
                "Could not open JPA EntityManager for transaction",
                new SQLTransientConnectionException("Connection is not available")))))
                .isEqualTo(Decision.RETRY_UNTIL_RECOVERED);
        assertThat(DeadLetters.classify(fromListener(
                new CannotGetJdbcConnectionException("Failed to obtain JDBC Connection"))))
                .isEqualTo(Decision.RETRY_UNTIL_RECOVERED);
        assertThat(DeadLetters.classify(fromListener(new QueryTimeoutException("timeout"))))
                .isEqualTo(Decision.RETRY_UNTIL_RECOVERED);
    }

    @Test
    @DisplayName("원인을 모르는 실패는 몇 번 재시도하고 DLT — 예: 없는 테이블")
    void unknownRetriesThenDlt() {
        assertThat(DeadLetters.classify(fromListener(new BadSqlGrammarException("upsert",
                "INSERT INTO demand_db.rm_item ...",
                new SQLException("relation \"demand_db.rm_item\" does not exist")))))
                .isEqualTo(Decision.RETRY_THEN_DEAD_LETTER);
        assertThat(DeadLetters.classify(fromListener(new IllegalStateException("bug"))))
                .isEqualTo(Decision.RETRY_THEN_DEAD_LETTER);
    }

    @Test
    @DisplayName("원인이 순환하는 예외에서도 멈춘다")
    void causeCycleTerminates() {
        RuntimeException a = new RuntimeException("a");
        RuntimeException b = new RuntimeException("b", a);
        a.initCause(b);

        assertThat(DeadLetters.classify(a)).isEqualTo(Decision.RETRY_THEN_DEAD_LETTER);
    }

    @Test
    @DisplayName("DLT와 재처리 그룹 이름은 원래 그룹에서 나온다")
    void names() {
        assertThat(DeadLetters.topicOf("madp-demand")).isEqualTo("madp-demand.dlt");
        assertThat(DeadLetters.replayGroupOf("madp-demand")).isEqualTo("madp-demand.dlt-replay");
    }
}
