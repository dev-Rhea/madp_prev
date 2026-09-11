package com.madp.domain.scm.application;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.common.web.response.PageResponse;
import com.madp.domain.scm.domain.entity.MrpPlan;
import com.madp.domain.scm.domain.repository.MrpPlanRepository;
import com.madp.domain.scm.domain.repository.SupplyRiskQueryRepository;
import com.madp.domain.scm.domain.vo.OrderType;
import com.madp.domain.scm.domain.vo.RiskLevel;
import com.madp.domain.scm.domain.vo.SupplyRisk;
import com.madp.domain.scm.domain.vo.SupplyRiskSearchCondition;
import com.madp.domain.scm.domain.vo.SupplyRiskSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 위험도 조회 검증.
 *
 * <p>확인하려는 것은 셋이다 — <b>회차를 어떻게 고르는가</b>, <b>판정을 저장값이 아니라
 * 오늘 기준으로 다시 내는가</b>, <b>품목 단위로 접을 때 가장 심각한 줄이 살아남는가</b>.
 */
@DisplayName("SupplyRiskService — 자재 위험도 조회")
class SupplyRiskServiceTest {

    private static final long PLAN_A = 100L;
    private static final long PLAN_B = 200L;
    private static final long RM_BOLT = 3002L;

    private static final LocalDate TODAY = LocalDate.of(2026, 9, 10);
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-09-10T09:00:00Z"), ZoneOffset.UTC);

    private FakeRiskRepository risks;
    private FakePlanRepository plans;
    private SupplyRiskService service;

    @BeforeEach
    void setUp() {
        risks = new FakeRiskRepository();
        plans = new FakePlanRepository();
        service = new SupplyRiskService(risks, plans, CLOCK);
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static SupplyRisk risk(LocalDate requireDate, LocalDate release,
                                   String onHand, String safetyStock,
                                   RiskLevel recorded) {
        boolean below = new BigDecimal(safetyStock).signum() > 0
                && new BigDecimal(onHand).compareTo(new BigDecimal(safetyStock)) < 0;

        return new SupplyRisk(RM_BOLT, "RM-BOLT", "ROH", requireDate, release,
                OrderType.PO, 7, bd("500"), bd("500"), bd(onHand), bd(safetyStock),
                RiskLevel.of(release, below, TODAY, 7), recorded);
    }

    private static MrpPlan finishedPlan(long id, String startedAt) {
        MrpPlan plan = MrpPlan.start(1L, LocalDate.of(2026, 9, 1),
                LocalDate.of(2026, 9, 30), Instant.parse(startedAt));
        plan.complete(0, false, Instant.parse(startedAt).plusSeconds(60));
        try {
            Field field = MrpPlan.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(plan, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return plan;
    }

    @Nested
    @DisplayName("회차 선택")
    class PlanResolution {

        @Test
        @DisplayName("지정하지 않으면 가장 최근에 끝난 회차를 본다")
        void defaultsToLatestFinished() {
            plans.latestFinished = finishedPlan(PLAN_B, "2026-09-10T02:00:00Z");
            risks.lines.add(risk(LocalDate.of(2026, 9, 20),
                    LocalDate.of(2026, 9, 13), "0", "0", RiskLevel.MEDIUM));

            service.search(new SupplyRiskSearchCondition(null, null, null, null, null, null),
                    0, 20);

            assertThat(risks.lastCondition.mrpPlanId()).isEqualTo(PLAN_B);
        }

        @Test
        @DisplayName("지정하면 그 회차를 본다 — 회차 비교용이다")
        void honoursExplicitPlan() {
            plans.latestFinished = finishedPlan(PLAN_B, "2026-09-10T02:00:00Z");

            service.search(
                    new SupplyRiskSearchCondition(PLAN_A, null, null, null, null, null), 0, 20);

            assertThat(risks.lastCondition.mrpPlanId()).isEqualTo(PLAN_A);
        }

        @Test
        @DisplayName("끝난 회차가 하나도 없으면 ERR_SC_068")
        void noFinishedRun() {
            assertThatThrownBy(() -> service.search(
                    new SupplyRiskSearchCondition(null, null, null, null, null, null), 0, 20))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).errorCode())
                    .isEqualTo(ErrorCode.ERR_SC_068);
        }
    }

    @Nested
    @DisplayName("목록")
    class Listing {

        @BeforeEach
        void givenPlan() {
            plans.latestFinished = finishedPlan(PLAN_A, "2026-09-10T02:00:00Z");
        }

        @Test
        @DisplayName("판정 기준일을 저장소에 넘긴다 — 구현이 now()를 부르면 테스트가 불가능해진다")
        void passesTodayDown() {
            service.search(new SupplyRiskSearchCondition(null, null, null, null, null, null),
                    0, 20);

            assertThat(risks.lastToday).isEqualTo(TODAY);
        }

        @Test
        @DisplayName("페이지 번호가 offset으로 환산된다")
        void translatesPageToOffset() {
            service.search(new SupplyRiskSearchCondition(null, null, null, null, null, null),
                    3, 20);

            assertThat(risks.lastOffset).isEqualTo(60);
            assertThat(risks.lastLimit).isEqualTo(20);
        }

        @Test
        @DisplayName("size 상한을 넘으면 잘린다")
        void clampsSize() {
            service.search(new SupplyRiskSearchCondition(null, null, null, null, null, null),
                    0, 10_000);

            assertThat(risks.lastLimit).isEqualTo(200);
        }

        @Test
        @DisplayName("음수 페이지는 첫 페이지로 본다")
        void negativePageIsFirst() {
            service.search(new SupplyRiskSearchCondition(null, null, null, null, null, null),
                    -5, 20);

            assertThat(risks.lastOffset).isZero();
        }

        @Test
        @DisplayName("전체 건수를 함께 준다 — 오프셋 페이징이라 총 페이지 수가 필요하다")
        void includesTotal() {
            risks.lines.add(risk(LocalDate.of(2026, 9, 20),
                    LocalDate.of(2026, 9, 13), "0", "0", RiskLevel.MEDIUM));
            risks.total = 137;

            PageResponse<SupplyRisk> page = service.search(
                    new SupplyRiskSearchCondition(null, null, null, null, null, null), 0, 20);

            assertThat(page.totalElements()).isEqualTo(137);
            assertThat(page.hasNext()).isTrue();
        }

        @Test
        @DisplayName("기간이 뒤집히면 ERR_SC_066")
        void rejectsInvertedPeriod() {
            assertThatThrownBy(() -> new SupplyRiskSearchCondition(
                    null, null, null, null,
                    LocalDate.of(2026, 9, 30), LocalDate.of(2026, 9, 1)))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).errorCode())
                    .isEqualTo(ErrorCode.ERR_SC_066);
        }
    }

    @Nested
    @DisplayName("부품별 상세")
    class ItemDetail {

        @Test
        @DisplayName("여러 소요일을 접으면 가장 심각한 줄이 요약을 정한다")
        void worstLineWins() {
            risks.lines.add(risk(LocalDate.of(2026, 9, 20),
                    LocalDate.of(2026, 9, 13), "0", "0", RiskLevel.MEDIUM));
            risks.lines.add(risk(LocalDate.of(2026, 9, 12),
                    LocalDate.of(2026, 9, 5), "0", "0", RiskLevel.MEDIUM));   // 이미 지남
            risks.lines.add(risk(LocalDate.of(2026, 10, 1),
                    LocalDate.of(2026, 9, 24), "0", "0", RiskLevel.LOW));

            SupplyRiskSummary summary = service.findByItem(PLAN_A, RM_BOLT, null, null);

            assertThat(summary.worstRisk()).isEqualTo(RiskLevel.HIGH);
            assertThat(summary.highCount()).isEqualTo(1);
            assertThat(summary.lineCount()).isEqualTo(3);
        }

        @Test
        @DisplayName("가장 빠른 발주일을 요약에 올린다 — 실제 마감이 그것이다")
        void earliestReleaseSurfaces() {
            risks.lines.add(risk(LocalDate.of(2026, 10, 1),
                    LocalDate.of(2026, 9, 24), "0", "0", RiskLevel.LOW));
            risks.lines.add(risk(LocalDate.of(2026, 9, 20),
                    LocalDate.of(2026, 9, 13), "0", "0", RiskLevel.MEDIUM));

            assertThat(service.findByItem(PLAN_A, RM_BOLT, null, null).earliestRelease())
                    .isEqualTo(LocalDate.of(2026, 9, 13));
        }

        @Test
        @DisplayName("발주 수량을 합산한다")
        void sumsOrderQty() {
            risks.lines.add(risk(LocalDate.of(2026, 9, 20),
                    LocalDate.of(2026, 9, 13), "0", "0", RiskLevel.MEDIUM));
            risks.lines.add(risk(LocalDate.of(2026, 10, 1),
                    LocalDate.of(2026, 9, 24), "0", "0", RiskLevel.LOW));

            assertThat(service.findByItem(PLAN_A, RM_BOLT, null, null).totalOrderQty())
                    .isEqualByComparingTo("1000");
        }

        @Test
        @DisplayName("줄은 소요일 순으로 정렬된다")
        void linesAreOrderedByRequireDate() {
            risks.lines.add(risk(LocalDate.of(2026, 10, 1),
                    LocalDate.of(2026, 9, 24), "0", "0", RiskLevel.LOW));
            risks.lines.add(risk(LocalDate.of(2026, 9, 12),
                    LocalDate.of(2026, 9, 5), "0", "0", RiskLevel.MEDIUM));

            assertThat(service.findByItem(PLAN_A, RM_BOLT, null, null).lines())
                    .extracting(SupplyRisk::requireDate)
                    .containsExactly(LocalDate.of(2026, 9, 12), LocalDate.of(2026, 10, 1));
        }

        @Test
        @DisplayName("결과가 없으면 ERR_SC_064")
        void noResultForItem() {
            assertThatThrownBy(() -> service.findByItem(PLAN_A, RM_BOLT, null, null))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).errorCode())
                    .isEqualTo(ErrorCode.ERR_SC_064);
        }
    }

    @Nested
    @DisplayName("재판정 — 저장값과 갈라지는 지점")
    class Reassessment {

        @Test
        @DisplayName("★ 계산 당시 MEDIUM이던 건이 오늘은 HIGH가 된다")
        void escalatesAsTimePasses() {
            // 9/5 발주 예정이었고 계산 당시엔 아직 여유가 있었다. 오늘은 9/10이다
            SupplyRisk line = risk(LocalDate.of(2026, 9, 12),
                    LocalDate.of(2026, 9, 5), "0", "0", RiskLevel.MEDIUM);

            assertThat(line.recordedRisk()).isEqualTo(RiskLevel.MEDIUM);
            assertThat(line.assessedRisk()).isEqualTo(RiskLevel.HIGH);
            assertThat(line.escalated())
                    .as("저장값만 보여줬다면 계획자는 이 건이 늦었다는 걸 모른다")
                    .isTrue();
        }

        @Test
        @DisplayName("상황이 그대로면 escalated가 아니다")
        void stableIsNotEscalated() {
            SupplyRisk line = risk(LocalDate.of(2026, 9, 20),
                    LocalDate.of(2026, 9, 13), "0", "0", RiskLevel.MEDIUM);

            assertThat(line.assessedRisk()).isEqualTo(RiskLevel.MEDIUM);
            assertThat(line.escalated()).isFalse();
        }

        @Test
        @DisplayName("발주까지 남은 일수는 달력일이다")
        void daysUntilReleaseIsCalendarDays() {
            SupplyRisk line = risk(LocalDate.of(2026, 9, 20),
                    LocalDate.of(2026, 9, 13), "0", "0", RiskLevel.MEDIUM);

            assertThat(line.daysUntilRelease(TODAY)).isEqualTo(3);
        }

        @Test
        @DisplayName("이미 지난 건은 음수로 나온다")
        void pastDueIsNegative() {
            SupplyRisk line = risk(LocalDate.of(2026, 9, 12),
                    LocalDate.of(2026, 9, 5), "0", "0", RiskLevel.MEDIUM);

            assertThat(line.daysUntilRelease(TODAY)).isEqualTo(-5);
        }

        @Test
        @DisplayName("안전재고 미달은 발주일과 무관하게 HIGH다")
        void safetyStockShortfall() {
            SupplyRisk line = risk(LocalDate.of(2026, 12, 1),
                    LocalDate.of(2026, 11, 20), "100", "500", RiskLevel.LOW);

            assertThat(line.belowSafetyStock()).isTrue();
            assertThat(line.assessedRisk()).isEqualTo(RiskLevel.HIGH);
        }
    }

    // --- 테스트 대역 -----------------------------------------------------------

    private static final class FakeRiskRepository implements SupplyRiskQueryRepository {

        private final List<SupplyRisk> lines = new ArrayList<>();
        private SupplyRiskSearchCondition lastCondition;
        private LocalDate lastToday;
        private long lastOffset;
        private int lastLimit;
        private long total;

        @Override
        public List<SupplyRisk> search(SupplyRiskSearchCondition condition, LocalDate today,
                                       long offset, int limit) {
            this.lastCondition = condition;
            this.lastToday = today;
            this.lastOffset = offset;
            this.lastLimit = limit;
            return lines;
        }

        @Override
        public long count(SupplyRiskSearchCondition condition, LocalDate today) {
            return total == 0 ? lines.size() : total;
        }

        @Override
        public List<SupplyRisk> findByItem(Long mrpPlanId, Long itemId,
                                           LocalDate from, LocalDate to, LocalDate today) {
            this.lastToday = today;
            return lines;
        }
    }

    /** 저장 경로는 쓰지 않는다. 조회 기본값 선택만 확인한다. */
    private static final class FakePlanRepository implements MrpPlanRepository {

        private MrpPlan latestFinished;

        @Override
        public MrpPlan save(MrpPlan plan) {
            throw new UnsupportedOperationException("not used in query tests");
        }

        @Override
        public void linkJobExecution(Long mrpPlanId, Long jobExecutionId) {
            throw new UnsupportedOperationException("not used in query tests");
        }

        @Override
        public Optional<MrpPlan> findById(Long mrpPlanId) {
            return Optional.ofNullable(latestFinished);
        }

        @Override
        public List<MrpPlan> findByProductionPlanId(Long productionPlanId) {
            return latestFinished == null ? List.of() : List.of(latestFinished);
        }

        @Override
        public Optional<MrpPlan> findLatest(Long productionPlanId) {
            return Optional.ofNullable(latestFinished);
        }

        @Override
        public Optional<MrpPlan> findLatestFinished() {
            return Optional.ofNullable(latestFinished);
        }
    }
}
