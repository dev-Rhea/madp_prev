package com.madp.domain.scm.batch;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.domain.scm.domain.repository.MrpLock;
import org.springframework.batch.core.job.DefaultJobKeyGenerator;
import org.springframework.batch.core.job.JobKeyGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * MRP 배치 구성 검증.
 *
 * <p>Job 실행 자체는 DB(Batch 메타 테이블)가 필요해 여기서 돌리지 못한다. 대신 <b>DB 없이
 * 확인 가능한 것</b>을 고정한다 — 파라미터 계약, 락의 소유권 규칙, skip 상한 판정.
 * 이 셋이 틀리면 회차가 뒤섞이거나 못 쓰는 계획이 정상으로 나간다.
 */
@DisplayName("MRP 배치")
class MrpBatchTest {

    private static final LocalDate FROM = LocalDate.of(2026, 9, 1);
    private static final LocalDate TO = LocalDate.of(2026, 9, 30);

    @Nested
    @DisplayName("Job 파라미터")
    class Parameters {

        /**
         * <p><b>{@code JobParameters.equals}로 비교하면 안 된다.</b> Batch 6의
         * {@code JobParameter}는 record이면서 equals를 <b>이름만</b> 비교하도록
         * 재정의했다 — 값이 달라도 같다고 나온다. JobInstance 동일성을 실제로 정하는 것은
         * {@code JobKeyGenerator}이므로 그것으로 확인한다.
         */
        @Test
        @DisplayName("★ 회차 ID가 JobInstance를 가른다 — 재시작이 같은 회차로 돌아오는 근거")
        void planIdIdentifiesTheInstance() {
            JobKeyGenerator keyGenerator = new DefaultJobKeyGenerator();

            String first = keyGenerator.generateKey(MrpJobParameters.of(100L, 1L, FROM, TO));
            String same = keyGenerator.generateKey(MrpJobParameters.of(100L, 1L, FROM, TO));
            String other = keyGenerator.generateKey(MrpJobParameters.of(101L, 1L, FROM, TO));

            assertThat(first)
                    .as("같은 파라미터면 같은 JobInstance로 이어진다 — 그래야 재시작이 성립한다")
                    .isEqualTo(same);
            assertThat(first)
                    .as("회차가 다르면 별개 JobInstance여야 한다")
                    .isNotEqualTo(other);
        }

        @Test
        @DisplayName("기간이 다르면 별개 회차다")
        void periodAlsoIdentifies() {
            JobKeyGenerator keyGenerator = new DefaultJobKeyGenerator();

            assertThat(keyGenerator.generateKey(MrpJobParameters.of(100L, 1L, FROM, TO)))
                    .isNotEqualTo(keyGenerator.generateKey(
                            MrpJobParameters.of(100L, 1L, FROM, TO.plusDays(1))));
        }

        @Test
        @DisplayName("넣은 값을 그대로 꺼낸다")
        void roundTrips() {
            var parameters = MrpJobParameters.of(100L, 55L, FROM, TO);

            assertThat(MrpJobParameters.mrpPlanId(parameters)).isEqualTo(100L);
            assertThat(MrpJobParameters.productionPlanId(parameters)).isEqualTo(55L);
            assertThat(MrpJobParameters.targetFrom(parameters)).isEqualTo(FROM);
            assertThat(MrpJobParameters.targetTo(parameters)).isEqualTo(TO);
        }

        @Test
        @DisplayName("파라미터가 없으면 즉시 끊는다 — 계산 한복판에서 터지면 늦다")
        void missingParameterFailsFast() {
            var empty = new org.springframework.batch.core.job.parameters.JobParameters();

            assertThatThrownBy(() -> MrpJobParameters.mrpPlanId(empty))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("mrpPlanId");
        }
    }

    @Nested
    @DisplayName("분산 락")
    class Lock {

        private FakeLock lock;

        @BeforeEach
        void setUp() {
            lock = new FakeLock();
        }

        @Test
        @DisplayName("두 번째 획득은 실패한다")
        void secondAcquireFails() {
            assertThat(lock.acquire(1L, Duration.ofMinutes(30))).isNotNull();
            assertThat(lock.acquire(1L, Duration.ofMinutes(30))).isNull();
        }

        @Test
        @DisplayName("다른 생산계획끼리는 막지 않는다")
        void differentPlansDoNotBlock() {
            assertThat(lock.acquire(1L, Duration.ofMinutes(30))).isNotNull();
            assertThat(lock.acquire(2L, Duration.ofMinutes(30))).isNotNull();
        }

        @Test
        @DisplayName("★ 남의 락은 풀지 못한다 — TTL 만료 후 가장 흔한 사고")
        void cannotReleaseSomeoneElsesLock() {
            String mine = lock.acquire(1L, Duration.ofMinutes(30));
            lock.expire(1L);                                    // TTL 만료
            String theirs = lock.acquire(1L, Duration.ofMinutes(30));   // 다른 실행이 잡음

            assertThat(lock.release(1L, mine))
                    .as("내 토큰이 아니므로 지워지면 안 된다")
                    .isFalse();
            assertThat(lock.isLocked(1L))
                    .as("두 번째 실행의 락은 그대로 살아 있어야 한다")
                    .isTrue();
            assertThat(lock.release(1L, theirs)).isTrue();
        }

        @Test
        @DisplayName("풀면 다시 잡을 수 있다")
        void releaseAllowsReacquire() {
            String token = lock.acquire(1L, Duration.ofMinutes(30));
            assertThat(lock.release(1L, token)).isTrue();
            assertThat(lock.acquire(1L, Duration.ofMinutes(30))).isNotNull();
        }

        @Test
        @DisplayName("토큰이 null이면 아무것도 하지 않는다")
        void nullTokenIsNoop() {
            lock.acquire(1L, Duration.ofMinutes(30));

            assertThat(lock.release(1L, null)).isFalse();
            assertThat(lock.isLocked(1L)).isTrue();
        }
    }

    @Nested
    @DisplayName("배치 설정")
    class Properties {

        @Test
        @DisplayName("운영 런북 기준값")
        void defaults() {
            MrpBatchProperties properties = MrpBatchProperties.defaults();

            assertThat(properties.skipLimit()).isEqualTo(100);
            assertThat(properties.maxAttempts()).isEqualTo(3);
            assertThat(properties.lockTtl()).isEqualTo(Duration.ofMinutes(30));
        }

        @Test
        @DisplayName("상한과 같으면 통과, 넘으면 실패")
        void skipLimitIsInclusive() {
            MrpBatchProperties properties = MrpBatchProperties.defaults();

            assertThat(properties.exceedsSkipLimit(100)).isFalse();
            assertThat(properties.exceedsSkipLimit(101)).isTrue();
        }

        @Test
        @DisplayName("잘못된 값은 만들 수 없다")
        void rejectsInvalidValues() {
            assertThatThrownBy(() -> new MrpBatchProperties(-1, 3, Duration.ofMinutes(1), 100))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new MrpBatchProperties(100, 0, Duration.ofMinutes(1), 100))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new MrpBatchProperties(100, 3, Duration.ofMinutes(1), 0))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("실패 사유")
    class Failures {

        @Test
        @DisplayName("중복 실행은 ERR_SC_062로 나간다")
        void alreadyRunningMapsToConflict() {
            assertThatThrownBy(() -> {
                throw new MrpAlreadyRunningException(55L);
            })
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).errorCode())
                    .isEqualTo(ErrorCode.ERR_SC_062);
        }

        @Test
        @DisplayName("skip 초과 메시지에 건수와 상한이 들어간다 — 로그만 보고 판단해야 한다")
        void skipLimitMessageCarriesNumbers() {
            var exception = new MrpSkipLimitExceededException(140, 100);

            assertThat(exception.skipped()).isEqualTo(140);
            assertThat(exception.limit()).isEqualTo(100);
            assertThat(exception.getMessage()).contains("140", "100");
        }
    }

    /**
     * 인메모리 락. <b>Redis 구현과 같은 소유권 규칙을 따른다.</b>
     *
     * <p>{@code expire()}로 TTL 만료를 흉내 내 "남의 락 해제" 상황을 만든다 —
     * Redis로는 30분을 기다려야 재현되는 시나리오다.
     */
    private static final class FakeLock implements MrpLock {

        private final Map<Long, String> held = new HashMap<>();

        @Override
        public String acquire(long productionPlanId, Duration ttl) {
            if (held.containsKey(productionPlanId)) {
                return null;
            }
            String token = UUID.randomUUID().toString();
            held.put(productionPlanId, token);
            return token;
        }

        @Override
        public boolean release(long productionPlanId, String token) {
            if (token == null) {
                return false;
            }
            // 내 토큰일 때만 지운다. Redis 쪽은 이 판정을 Lua로 원자적으로 한다
            return held.remove(productionPlanId, token);
        }

        @Override
        public boolean isLocked(long productionPlanId) {
            return held.containsKey(productionPlanId);
        }

        /** TTL 만료. 해제 코드를 거치지 않고 사라진다. */
        void expire(long productionPlanId) {
            held.remove(productionPlanId);
        }
    }
}
