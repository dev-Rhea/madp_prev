package com.madp.domain.scm.domain.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("MrpPlan — MRP 회차")
class MrpPlanTest {

    private static final LocalDate FROM = LocalDate.of(2026, 9, 1);
    private static final LocalDate TO = LocalDate.of(2026, 9, 30);
    private static final Instant STARTED = Instant.parse("2026-09-01T00:00:00Z");
    private static final Instant FINISHED = Instant.parse("2026-09-01T00:03:00Z");

    private static MrpPlan running() {
        return MrpPlan.start(1L, FROM, TO, STARTED);
    }

    @Test
    @DisplayName("시작하면 RUNNING이다")
    void startsRunning() {
        MrpPlan plan = running();

        assertThat(plan.getStatus()).isEqualTo(MrpPlanStatus.RUNNING);
        assertThat(plan.getStatus().isFinished()).isFalse();
        assertThat(plan.getFinishedAt()).isNull();
    }

    @Test
    @DisplayName("예외 없이 끝나면 COMPLETED")
    void completesClean() {
        MrpPlan plan = running();
        plan.complete(0, false, FINISHED);

        assertThat(plan.getStatus()).isEqualTo(MrpPlanStatus.COMPLETED);
        assertThat(plan.getFinishedAt()).isEqualTo(FINISHED);
    }

    @Test
    @DisplayName("★ ERROR가 있으면 COMPLETED_WITH_ERROR — 구멍 난 계획을 정상으로 표시하지 않는다")
    void completesWithError() {
        MrpPlan plan = running();
        plan.complete(3, true, FINISHED);

        assertThat(plan.getStatus()).isEqualTo(MrpPlanStatus.COMPLETED_WITH_ERROR);
        assertThat(plan.getExceptionCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("WARN만 있으면 COMPLETED다 — 건수는 세되 등급을 낮추지 않는다")
    void warningsDoNotDowngrade() {
        MrpPlan plan = running();
        plan.complete(5, false, FINISHED);

        assertThat(plan.getStatus()).isEqualTo(MrpPlanStatus.COMPLETED);
        assertThat(plan.getExceptionCount()).isEqualTo(5);
    }

    @Test
    @DisplayName("이미 끝난 회차는 다시 끝낼 수 없다")
    void cannotFinishTwice() {
        MrpPlan plan = running();
        plan.complete(0, false, FINISHED);

        assertThatThrownBy(() -> plan.complete(0, false, FINISHED))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already finished");
    }

    @Test
    @DisplayName("기간이 뒤집히면 만들 수 없다")
    void rejectsInvertedPeriod() {
        assertThatThrownBy(() -> MrpPlan.start(1L, TO, FROM, STARTED))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("targetFrom");
    }

    @Test
    @DisplayName("실패해도 흔적이 남는다")
    void failLeavesTrace() {
        MrpPlan plan = running();
        plan.fail(FINISHED);

        assertThat(plan.getStatus()).isEqualTo(MrpPlanStatus.FAILED);
        assertThat(plan.getFinishedAt()).isEqualTo(FINISHED);
    }
}
