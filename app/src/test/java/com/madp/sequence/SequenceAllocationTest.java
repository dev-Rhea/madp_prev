package com.madp.sequence;

import com.madp.support.IntegrationTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 시퀀스 할당 규칙.
 *
 * <h2>무엇을 막는 테스트인가</h2>
 * 엔티티는 {@code allocationSize = 500}으로 선언돼 있는데 DDL은 {@code INCREMENT 1}이었다.
 * Hibernate의 {@code PooledOptimizer}는 {@code nextval}이 돌려준 값을 <b>블록의 끝</b>으로
 * 보고 {@code hi-499 .. hi}를 자기 것으로 쓴다. INCREMENT가 1이면
 *
 * <pre>
 *   1번째 nextval → 1   → 첫 블록 보호 장치가 걸려 {1}만 사용
 *   2번째 nextval → 2   → 시작값 2-499 = -497
 * </pre>
 *
 * 즉 <b>음수 ID가 나오고 이미 발급한 1, 2와 충돌한다.</b>
 *
 * <p>Hibernate 7은 이 불일치를 부팅 때 잡는다 — {@code SequenceMismatchStrategy}
 * 기본값이 {@code EXCEPTION}이다. 그래서 이 테스트가 도는 것 자체가 이미
 * <b>DDL과 {@code allocationSize}가 맞다는 증거</b>다. 아래 단언들은 그 위에서
 * 규칙을 못 박는다.
 *
 * <h2>START가 500인 이유</h2>
 * {@code PooledOptimizer}에는 첫 블록 보호 장치가 있다 —
 * {@code hi < incrementSize || hi == initialValue}면 블록을 {@code hi} 하나로 줄인다.
 * {@code START 1}이면 첫 호출이 이 분기를 타고, JDBC 벌크 경로가 같은 예외를 흉내
 * 내야 한다. 500에서 시작하면 양쪽 모두 "{@code hi-499 .. hi}" 하나만 지키면 된다.
 */
@DisplayName("시퀀스 할당 — allocationSize와 INCREMENT")
class SequenceAllocationTest extends IntegrationTestSupport {

    /** 엔티티 {@code allocationSize}, DDL {@code INCREMENT BY}, {@code MrpBulkInsert.ID_BLOCK}. */
    private static final long BLOCK = 500L;

    @Autowired
    private JdbcTemplate jdbc;

    @Nested
    @DisplayName("DDL")
    class Ddl {

        @ParameterizedTest(name = "{0}.{1}")
        @CsvSource({
                "scm_db,        mrp_result_seq",
                "scm_db,        mrp_pegging_seq",
                "scm_db,        mrp_exception_seq",
                "production_db, production_order_seq"
        })
        @DisplayName("★ INCREMENT가 allocationSize와 같다")
        void incrementMatchesAllocationSize(String schema, String name) {
            Long increment = jdbc.queryForObject("""
                    SELECT increment_by FROM pg_sequences
                    WHERE schemaname = ? AND sequencename = ?
                    """, Long.class, schema, name);

            assertThat(increment)
                    .as("%s.%s — 어긋나면 ID가 음수로 나오고 충돌한다", schema, name)
                    .isEqualTo(BLOCK);
        }

        @ParameterizedTest(name = "{0}.{1}")
        @CsvSource({
                "scm_db,        mrp_result_seq",
                "scm_db,        mrp_pegging_seq",
                "scm_db,        mrp_exception_seq",
                "production_db, production_order_seq"
        })
        @DisplayName("START가 첫 블록 보호 장치를 건드리지 않는다")
        void startsPastTheGuard(String schema, String name) {
            Long start = jdbc.queryForObject("""
                    SELECT start_value FROM pg_sequences
                    WHERE schemaname = ? AND sequencename = ?
                    """, Long.class, schema, name);

            assertThat(start)
                    .as("hi < incrementSize면 Hibernate가 블록을 하나로 줄인다")
                    .isGreaterThanOrEqualTo(BLOCK);
        }
    }

    @Nested
    @DisplayName("블록 규칙")
    class Blocks {

        private long nextval(String sequence) {
            Long value = jdbc.queryForObject("SELECT nextval('" + sequence + "')", Long.class);
            return value == null ? 0L : value;
        }

        @Test
        @DisplayName("★ 연속한 두 블록이 겹치지 않는다")
        void blocksDoNotOverlap() {
            long first = nextval("scm_db.mrp_result_seq");
            long second = nextval("scm_db.mrp_result_seq");

            long firstBlockEnd = first;
            long secondBlockStart = second - BLOCK + 1;

            assertThat(secondBlockStart)
                    .as("두 번째 블록은 첫 번째가 끝난 다음부터여야 한다")
                    .isGreaterThan(firstBlockEnd);
        }

        @Test
        @DisplayName("한 번의 nextval이 정확히 500개를 준다")
        void oneCallYieldsOneBlock() {
            long before = nextval("scm_db.mrp_pegging_seq");
            long after = nextval("scm_db.mrp_pegging_seq");

            assertThat(after - before).isEqualTo(BLOCK);
        }

        @Test
        @DisplayName("★ 첫 블록에서도 ID가 음수가 되지 않는다")
        void firstBlockIsNotNegative() {
            // 이 테스트가 도는 시점에는 이미 다른 테스트가 시퀀스를 썼을 수 있다.
            // 그래서 "지금까지 나온 값" 대신 최소 가능값을 확인한다
            Long start = jdbc.queryForObject("""
                    SELECT start_value FROM pg_sequences
                    WHERE schemaname = 'scm_db' AND sequencename = 'mrp_result_seq'
                    """, Long.class);

            assertThat(start - BLOCK + 1)
                    .as("첫 nextval이 돌려주는 값에서 블록을 펼쳐도 1 이상이어야 한다")
                    .isGreaterThanOrEqualTo(1L);
        }
    }
}
