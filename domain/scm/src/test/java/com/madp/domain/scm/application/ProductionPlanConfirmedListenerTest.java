package com.madp.domain.scm.application;

import com.madp.common.event.ProductionPlanConfirmedEvent;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.domain.scm.application.MrpJobLauncher.MrpRunAccepted;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * 생산계획 확정 → MRP 트리거 검증.
 *
 * <p>확인할 것은 셋이다 — <b>대상 기간을 어떻게 잡는가</b>, <b>중복 확정이 중복 실행으로
 * 이어지지 않는가</b>, <b>MRP가 못 떠도 확정이 무사한가</b>.
 */
@DisplayName("ProductionPlanConfirmedListener — MRP 자동 트리거")
class ProductionPlanConfirmedListenerTest {

    private static final long PLAN_ID = 2001L;

    private static ProductionPlanConfirmedEvent confirmedOn(LocalDate planDate) {
        return new ProductionPlanConfirmedEvent(
                PLAN_ID, 0L, 1L, 1L, 1001L, null,
                planDate, new BigDecimal("100"), Instant.parse("2026-09-01T00:00:00Z"));
    }

    @Nested
    @DisplayName("대상 기간")
    class Period {

        @Test
        @DisplayName("★ 하루가 아니라 그 달 전체를 계산한다")
        void spansTheWholeMonth() {
            RecordingLauncher launcher = RecordingLauncher.accepting();
            new ProductionPlanConfirmedListener(launcher)
                    .on(confirmedOn(LocalDate.of(2026, 9, 15)));

            assertThat(launcher.calls).hasSize(1);
            assertThat(launcher.calls.getFirst().from()).isEqualTo(LocalDate.of(2026, 9, 1));
            assertThat(launcher.calls.getFirst().to()).isEqualTo(LocalDate.of(2026, 9, 30));
        }

        @Test
        @DisplayName("달의 마지막 날을 정확히 잡는다 — 2월도 윤년도")
        void handlesMonthEnds() {
            RecordingLauncher launcher = RecordingLauncher.accepting();
            ProductionPlanConfirmedListener listener =
                    new ProductionPlanConfirmedListener(launcher);

            listener.on(confirmedOn(LocalDate.of(2026, 2, 10)));
            listener.on(confirmedOn(LocalDate.of(2028, 2, 10)));   // 윤년

            assertThat(launcher.calls.get(0).to()).isEqualTo(LocalDate.of(2026, 2, 28));
            assertThat(launcher.calls.get(1).to()).isEqualTo(LocalDate.of(2028, 2, 29));
        }

        @Test
        @DisplayName("1일에 확정해도 그 달 전체다")
        void firstDayOfMonth() {
            RecordingLauncher launcher = RecordingLauncher.accepting();
            new ProductionPlanConfirmedListener(launcher)
                    .on(confirmedOn(LocalDate.of(2026, 12, 1)));

            assertThat(launcher.calls.getFirst().from()).isEqualTo(LocalDate.of(2026, 12, 1));
            assertThat(launcher.calls.getFirst().to()).isEqualTo(LocalDate.of(2026, 12, 31));
        }
    }

    @Nested
    @DisplayName("중복 트리거")
    class Duplicate {

        @Test
        @DisplayName("★ 30건을 차례로 확정해도 MRP는 한 번만 뜬다")
        void lockCoalescesRepeatedConfirmations() {
            // 첫 번째는 접수되고, 이후는 락에 막힌다
            CountingLauncher launcher = new CountingLauncher();
            ProductionPlanConfirmedListener listener =
                    new ProductionPlanConfirmedListener(launcher);

            for (int day = 1; day <= 30; day++) {
                listener.on(confirmedOn(LocalDate.of(2026, 9, day)));
            }

            assertThat(launcher.attempts)
                    .as("리스너는 매번 시도한다 — 합치는 것은 락이다")
                    .isEqualTo(30);
            assertThat(launcher.accepted)
                    .as("실제로 접수된 것은 하나뿐")
                    .isEqualTo(1);
        }

        @Test
        @DisplayName("락 충돌은 예외를 밖으로 내보내지 않는다 — 오류가 아니라 합치기다")
        void alreadyRunningIsNotAnError() {
            RecordingLauncher launcher =
                    RecordingLauncher.failingWith(ErrorCode.ERR_SC_062);

            assertThatCode(() -> new ProductionPlanConfirmedListener(launcher)
                    .on(confirmedOn(LocalDate.of(2026, 9, 15))))
                    .doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("MRP가 못 떠도 확정은 무사하다")
    class Resilience {

        @Test
        @DisplayName("★ 어떤 BusinessException도 밖으로 나가지 않는다")
        void swallowsBusinessExceptions() {
            for (ErrorCode code : List.of(ErrorCode.ERR_SC_060, ErrorCode.ERR_SC_061,
                    ErrorCode.ERR_SC_066, ErrorCode.ERR_BATCH_006)) {

                RecordingLauncher launcher = RecordingLauncher.failingWith(code);

                assertThatCode(() -> new ProductionPlanConfirmedListener(launcher)
                        .on(confirmedOn(LocalDate.of(2026, 9, 15))))
                        .as("%s", code)
                        .doesNotThrowAnyException();
            }
        }

        @Test
        @DisplayName("예상 못 한 예외도 삼킨다 — 확정은 이미 커밋됐다")
        void swallowsUnexpectedExceptions() {
            MrpJobLauncher exploding = new MrpJobLauncher(null, null, null, null, null, null) {
                @Override
                public MrpRunAccepted launch(long productionPlanId,
                                             LocalDate targetFrom, LocalDate targetTo) {
                    throw new IllegalStateException("job repository is down");
                }
            };

            assertThatCode(() -> new ProductionPlanConfirmedListener(exploding)
                    .on(confirmedOn(LocalDate.of(2026, 9, 15))))
                    .doesNotThrowAnyException();
        }
    }

    // --- 테스트 대역 -----------------------------------------------------------

    /** 호출을 기록하거나 지정한 코드로 실패한다. */
    private static class RecordingLauncher extends MrpJobLauncher {

        private final List<Call> calls = new ArrayList<>();
        private final ErrorCode failure;

        private RecordingLauncher(ErrorCode failure) {
            super(null, null, null, null, null, null);
            this.failure = failure;
        }

        static RecordingLauncher accepting() {
            return new RecordingLauncher(null);
        }

        static RecordingLauncher failingWith(ErrorCode code) {
            return new RecordingLauncher(code);
        }

        @Override
        public MrpRunAccepted launch(long productionPlanId,
                                     LocalDate targetFrom, LocalDate targetTo) {
            calls.add(new Call(productionPlanId, targetFrom, targetTo));
            if (failure != null) {
                throw new BusinessException(failure);
            }
            return new MrpRunAccepted(901L, 301L, "STARTING");
        }

        record Call(long productionPlanId, LocalDate from, LocalDate to) {
        }
    }

    /** 첫 호출만 접수하고 나머지는 락 충돌로 튕긴다 — 실제 분산 락의 동작. */
    private static class CountingLauncher extends MrpJobLauncher {

        private int attempts;
        private int accepted;

        CountingLauncher() {
            super(null, null, null, null, null, null);
        }

        @Override
        public MrpRunAccepted launch(long productionPlanId,
                                     LocalDate targetFrom, LocalDate targetTo) {
            attempts++;
            if (accepted > 0) {
                throw new BusinessException(ErrorCode.ERR_SC_062);
            }
            accepted++;
            return new MrpRunAccepted(901L, 301L, "STARTING");
        }
    }
}
