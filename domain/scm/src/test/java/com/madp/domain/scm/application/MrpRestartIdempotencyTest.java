package com.madp.domain.scm.application;

import com.madp.domain.scm.domain.entity.MrpException;
import com.madp.domain.scm.domain.entity.MrpPegging;
import com.madp.domain.scm.domain.entity.MrpPlan;
import com.madp.domain.scm.domain.entity.MrpPlanStatus;
import com.madp.domain.scm.domain.entity.MrpResult;
import com.madp.domain.scm.domain.repository.MrpExceptionRepository;
import com.madp.domain.scm.domain.repository.MrpPeggingRepository;
import com.madp.domain.scm.domain.repository.MrpResultRepository;
import com.madp.domain.scm.domain.service.MrpQuantityPolicy;
import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.domain.scm.domain.vo.MrpCalculation;
import com.madp.domain.scm.domain.vo.MrpExceptionCode;
import com.madp.domain.scm.domain.vo.MrpLine;
import com.madp.domain.scm.domain.vo.OrderType;
import com.madp.domain.scm.domain.vo.PeggingLink;
import com.madp.domain.scm.domain.vo.PeggingNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 재시작 멱등성 검증.
 *
 * <p><b>같은 파라미터로 다시 돌리면 결과가 같아야 한다.</b> 중단된 실행이 남긴 절반짜리
 * 결과 위에 그냥 덧쓰면 같은 소요가 두 번 잡히고, 그 계획으로 발주하면 자재가 두 배로
 * 들어온다. 예외는 나지 않는다.
 *
 * <p>지우는 범위가 <b>이 회차뿐</b>이라는 것도 함께 확인한다 — 과거 회차까지 지우면
 * 회차 비교가 사라진다.
 */
@DisplayName("MRP 재시작 멱등성")
class MrpRestartIdempotencyTest {

    private static final long PLAN_A = 100L;
    private static final long PLAN_B = 200L;
    private static final long FG_A = 1001L;
    private static final long SA_ENGINE = 2001L;

    private static final LocalDate SEP_15 = LocalDate.of(2026, 9, 15);
    private static final LocalDate SEP_10 = LocalDate.of(2026, 9, 10);
    private static final LocalDate TODAY = LocalDate.of(2026, 9, 1);

    private FakeResultRepository results;
    private FakePeggingRepository peggings;
    private FakeExceptionRepository exceptions;
    private MrpResultWriter writer;

    @BeforeEach
    void setUp() {
        results = new FakeResultRepository();
        peggings = new FakePeggingRepository();
        exceptions = new FakeExceptionRepository();
        writer = new MrpResultWriter(results, peggings, exceptions,
                MrpQuantityPolicy.defaults());
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static MrpLine line(long itemId, String code, int llc, LocalDate requireDate,
                                LocalDate release, List<MrpExceptionCode> codes) {
        return new MrpLine(itemId, code, "ROH", llc, requireDate,
                bd("100"), bd("100"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                bd("100"), LotSizingPolicy.L4L, null, bd("100"),
                release, OrderType.WO, 5, codes);
    }

    private static MrpCalculation calculation() {
        MrpLine fg = line(FG_A, "FG-A", 0, SEP_15, SEP_10,
                List.of(MrpExceptionCode.ERR_SC_901));
        MrpLine engine = line(SA_ENGINE, "SA-ENGINE", 1, SEP_10,
                LocalDate.of(2026, 9, 8), List.of());

        List<PeggingLink> links = List.of(
                new PeggingLink(PeggingNode.item(FG_A, SEP_15),
                        PeggingNode.item(SA_ENGINE, SEP_10), bd("100")));

        return new MrpCalculation(List.of(fg, engine), links, 1);
    }

    @Nested
    @DisplayName("결과 삭제")
    class Purge {

        @Test
        @DisplayName("★ 두 번 써도 결과가 늘지 않는다")
        void rerunDoesNotDuplicate() {
            writer.write(PLAN_A, calculation(), TODAY);
            int afterFirst = results.saved.size();

            writer.purge(PLAN_A);
            writer.write(PLAN_A, calculation(), TODAY);

            assertThat(results.saved)
                    .as("지우지 않고 덧쓰면 같은 소요가 두 번 잡힌다")
                    .hasSize(afterFirst);
        }

        @Test
        @DisplayName("Pegging과 예외도 함께 지워진다 — 결과만 지우면 고아 행이 남는다")
        void purgesChildRowsToo() {
            writer.write(PLAN_A, calculation(), TODAY);

            writer.purge(PLAN_A);

            assertThat(results.saved).isEmpty();
            assertThat(peggings.saved).isEmpty();
            assertThat(exceptions.saved).isEmpty();
        }

        @Test
        @DisplayName("★ 다른 회차는 건드리지 않는다 — 회차 비교가 그것으로 성립한다")
        void leavesOtherRunsAlone() {
            writer.write(PLAN_A, calculation(), TODAY);
            writer.write(PLAN_B, calculation(), TODAY);

            writer.purge(PLAN_A);

            assertThat(results.saved)
                    .extracting(MrpResult::getMrpPlanId)
                    .containsOnly(PLAN_B);
            assertThat(peggings.saved).isNotEmpty();
        }

        @Test
        @DisplayName("첫 실행이면 0을 돌려준다 — 재시작 여부 판정에 쓰인다")
        void firstRunPurgesNothing() {
            assertThat(writer.purge(PLAN_A)).isZero();
        }

        @Test
        @DisplayName("지운 행 수를 합산해 돌려준다")
        void reportsPurgedCount() {
            writer.write(PLAN_A, calculation(), TODAY);

            // 결과 2 + Pegging 1 + 예외 1
            assertThat(writer.purge(PLAN_A)).isEqualTo(4);
        }
    }

    @Nested
    @DisplayName("ID 사전 할당")
    class IdAssignment {

        private MrpResult row() {
            return MrpResult.of(PLAN_A,
                    line(FG_A, "FG-A", 0, SEP_15, SEP_10, List.of()),
                    com.madp.domain.scm.domain.vo.RiskLevel.MEDIUM, 3);
        }

        @Test
        @DisplayName("★ ID를 두 번 붙일 수 없다 — Pegging이 엉뚱한 행을 가리키게 된다")
        void cannotAssignTwice() {
            MrpResult result = row();
            result.assignId(1L);

            assertThatThrownBy(() -> result.assignId(2L))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("already has an id");
        }

        @Test
        @DisplayName("null ID는 거부한다")
        void rejectsNullId() {
            assertThatThrownBy(() -> row().assignId(null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("붙인 ID가 그대로 읽힌다")
        void assignedIdIsReadable() {
            MrpResult result = row();
            result.assignId(4242L);

            assertThat(result.getId()).isEqualTo(4242L);
        }
    }

    @Nested
    @DisplayName("회차 재개")
    class Reopen {

        @Test
        @DisplayName("실패한 회차를 다시 RUNNING으로 되돌린다")
        void reopenResetsStatus() {
            MrpPlan plan = MrpPlan.start(1L, LocalDate.of(2026, 9, 1),
                    LocalDate.of(2026, 9, 30), Instant.parse("2026-09-01T00:00:00Z"));
            plan.fail(Instant.parse("2026-09-01T00:01:00Z"));

            plan.reopen(Instant.parse("2026-09-01T10:00:00Z"));

            assertThat(plan.getStatus()).isEqualTo(MrpPlanStatus.RUNNING);
            assertThat(plan.getFinishedAt()).isNull();
            assertThat(plan.getStartedAt()).isEqualTo(Instant.parse("2026-09-01T10:00:00Z"));
        }

        @Test
        @DisplayName("예외 건수도 초기화된다 — 이어 세면 두 실행의 합이 된다")
        void reopenResetsExceptionCount() {
            MrpPlan plan = MrpPlan.start(1L, LocalDate.of(2026, 9, 1),
                    LocalDate.of(2026, 9, 30), Instant.parse("2026-09-01T00:00:00Z"));
            plan.complete(37, true, Instant.parse("2026-09-01T00:01:00Z"));

            plan.reopen(Instant.parse("2026-09-01T10:00:00Z"));

            assertThat(plan.getExceptionCount()).isZero();
        }

        @Test
        @DisplayName("재개한 회차는 다시 완료할 수 있다")
        void reopenedPlanCanCompleteAgain() {
            MrpPlan plan = MrpPlan.start(1L, LocalDate.of(2026, 9, 1),
                    LocalDate.of(2026, 9, 30), Instant.parse("2026-09-01T00:00:00Z"));
            plan.fail(Instant.parse("2026-09-01T00:01:00Z"));
            plan.reopen(Instant.parse("2026-09-01T10:00:00Z"));

            plan.complete(0, false, Instant.parse("2026-09-01T10:05:00Z"));

            assertThat(plan.getStatus()).isEqualTo(MrpPlanStatus.COMPLETED);
        }
    }

    // --- 테스트 대역 -----------------------------------------------------------

    private static void assignId(Object entity, Long value) {
        try {
            Field field = entity.getClass().getDeclaredField("id");
            field.setAccessible(true);
            field.set(entity, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("failed to assign id", e);
        }
    }

    private static final class FakeResultRepository implements MrpResultRepository {

        private final List<MrpResult> saved = new ArrayList<>();
        private final AtomicLong sequence = new AtomicLong(1000L);

        @Override
        public List<MrpResult> saveAll(List<MrpResult> rows) {
            rows.forEach(row -> assignId(row, sequence.incrementAndGet()));
            saved.addAll(rows);
            return rows;
        }

        @Override
        public List<MrpResult> findByPlanId(Long mrpPlanId) {
            return saved.stream().filter(r -> r.getMrpPlanId().equals(mrpPlanId)).toList();
        }

        @Override
        public int deleteByPlanId(Long mrpPlanId) {
            List<MrpResult> doomed = findByPlanId(mrpPlanId);
            saved.removeAll(doomed);
            return doomed.size();
        }

        @Override
        public long countByPlanId(Long mrpPlanId) {
            return findByPlanId(mrpPlanId).size();
        }

        Long idOf(long itemId) {
            return saved.stream().filter(r -> r.getItemId() == itemId)
                    .map(MrpResult::getId).findFirst().orElse(null);
        }
    }

    /** 결과 행을 통해 회차를 알아내는 구조를 흉내 낸다. */
    private final class FakePeggingRepository implements MrpPeggingRepository {

        private final List<MrpPegging> saved = new ArrayList<>();

        @Override
        public List<MrpPegging> saveAll(List<MrpPegging> links) {
            saved.addAll(links);
            return links;
        }

        @Override
        public int deleteByPlanId(Long mrpPlanId) {
            List<Long> resultIds = results.findByPlanId(mrpPlanId).stream()
                    .map(MrpResult::getId)
                    .toList();
            List<MrpPegging> doomed = saved.stream()
                    .filter(p -> resultIds.contains(p.getMrpResultId()))
                    .toList();
            saved.removeAll(doomed);
            return doomed.size();
        }

        @Override
        public List<MrpPegging> findByResultId(Long mrpResultId) {
            return saved.stream()
                    .filter(p -> p.getMrpResultId().equals(mrpResultId))
                    .toList();
        }

        @Override
        public List<MrpPegging> findByProductionPlanId(Long productionPlanId) {
            return List.of();
        }
    }

    private static final class FakeExceptionRepository implements MrpExceptionRepository {

        private final List<MrpException> saved = new ArrayList<>();

        @Override
        public List<MrpException> saveAll(List<MrpException> rows) {
            saved.addAll(rows);
            return rows;
        }

        @Override
        public int deleteByPlanId(Long mrpPlanId) {
            List<MrpException> doomed = findByPlanId(mrpPlanId);
            saved.removeAll(doomed);
            return doomed.size();
        }

        @Override
        public List<MrpException> findByPlanId(Long mrpPlanId) {
            return saved.stream().filter(e -> e.getMrpPlanId().equals(mrpPlanId)).toList();
        }
    }
}
