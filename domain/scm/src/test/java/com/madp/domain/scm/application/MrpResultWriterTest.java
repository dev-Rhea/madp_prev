package com.madp.domain.scm.application;

import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.domain.scm.domain.entity.MrpException;
import com.madp.domain.scm.domain.entity.MrpPegging;
import com.madp.domain.scm.domain.entity.MrpResult;
import com.madp.domain.scm.domain.repository.MrpExceptionRepository;
import com.madp.domain.scm.domain.repository.MrpPeggingRepository;
import com.madp.domain.scm.domain.repository.MrpResultRepository;
import com.madp.domain.scm.domain.service.MrpQuantityPolicy;
import com.madp.domain.scm.domain.vo.MrpCalculation;
import com.madp.domain.scm.domain.vo.MrpExceptionCode;
import com.madp.domain.scm.domain.vo.MrpLine;
import com.madp.domain.scm.domain.vo.MrpSeverity;
import com.madp.domain.scm.domain.vo.OrderType;
import com.madp.domain.scm.domain.vo.PeggingLink;
import com.madp.domain.scm.domain.vo.PeggingNode;
import com.madp.domain.scm.domain.vo.PeggingSourceType;
import com.madp.domain.scm.domain.vo.RiskLevel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * MRP 결과 영속화 검증.
 *
 * <p>여기서 확인하려는 것은 <b>계산 결과가 손실이나 왜곡 없이 행으로 옮겨지는가</b>다.
 * 특히 Pegging은 계산 중에 {@code (품목, 소요일)}로만 식별되던 노드를 저장된 결과 행의
 * PK로 치환해야 하므로, 이 옮겨붙이기가 틀리면 근거가 엉뚱한 발주에 붙는다.
 */
@DisplayName("MrpResultWriter — MRP 결과 저장")
class MrpResultWriterTest {

    private static final long MRP_PLAN_ID = 7L;
    private static final long FG_A = 1001L;
    private static final long SA_ENGINE = 2001L;
    private static final long PLAN_P1 = 501L;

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
                                String gross, String net, String orderQty,
                                LocalDate release, List<MrpExceptionCode> codes) {
        return new MrpLine(itemId, code, "ROH", llc, requireDate,
                bd(gross), bd(gross), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                bd(net), LotSizingPolicy.L4L, null, bd(orderQty),
                release, release == null ? null : OrderType.WO, 5, codes);
    }

    /** 완제품 → 반제품 한 단계. 근거 생산계획까지 연결된 상태. */
    private static MrpCalculation twoLevelCalculation() {
        MrpLine fg = line(FG_A, "FG-A", 0, SEP_15, "100", "100", "100", SEP_10, List.of());
        MrpLine engine = line(SA_ENGINE, "SA-ENGINE", 1, SEP_10,
                "100", "100", "100", LocalDate.of(2026, 9, 8), List.of());

        List<PeggingLink> links = List.of(
                new PeggingLink(PeggingNode.demand(PLAN_P1, SEP_15),
                        PeggingNode.item(FG_A, SEP_15), bd("100")),
                new PeggingLink(PeggingNode.item(FG_A, SEP_15),
                        PeggingNode.item(SA_ENGINE, SEP_10), bd("100")));

        return new MrpCalculation(List.of(fg, engine), links, 1);
    }

    @Nested
    @DisplayName("결과 행")
    class Results {

        @Test
        @DisplayName("계산된 줄 수만큼 저장된다")
        void savesEveryLine() {
            MrpResultWriter.WriteSummary summary =
                    writer.write(MRP_PLAN_ID, twoLevelCalculation(), TODAY);

            assertThat(summary.resultCount()).isEqualTo(2);
            assertThat(results.saved).hasSize(2);
        }

        @Test
        @DisplayName("skip된 줄도 남긴다 — 계산 못 한 것과 필요 없는 것은 다르다")
        void keepsSkippedLines() {
            MrpLine skipped = new MrpLine(FG_A, null, null, 0, SEP_15,
                    bd("100"), bd("100"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    bd("100"), null, null, BigDecimal.ZERO, null, null, null,
                    List.of(MrpExceptionCode.ERR_SC_904));

            writer.write(MRP_PLAN_ID, new MrpCalculation(List.of(skipped), List.of(), 0), TODAY);

            assertThat(results.saved).hasSize(1);
            assertThat(results.saved.getFirst().getOrderReleaseDate()).isNull();
            assertThat(results.saved.getFirst().getRiskLevel())
                    .as("발주일을 못 냈으면 위험도는 판정 불가가 아니라 HIGH다")
                    .isEqualTo(RiskLevel.HIGH);
        }

        @Test
        @DisplayName("계산 정밀도(6)를 저장 정밀도(3)로 줄인다")
        void reducesScale() {
            MrpLine precise = new MrpLine(FG_A, "FG-A", "FERT", 0, SEP_15,
                    bd("100.1234565"), bd("100.1234565"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    BigDecimal.ZERO, bd("100.1234565"), LotSizingPolicy.L4L, null, bd("101"),
                    SEP_10, OrderType.WO, 5, List.of());

            writer.write(MRP_PLAN_ID, new MrpCalculation(List.of(precise), List.of(), 0), TODAY);

            assertThat(results.saved.getFirst().getGrossRequirement())
                    .isEqualByComparingTo("100.123");
            assertThat(results.saved.getFirst().getGrossRequirement().scale()).isEqualTo(3);
        }

        @Test
        @DisplayName("위험도는 저장 시점에 굳는다 — 나중에 조회해도 바뀌지 않는다")
        void freezesRiskLevel() {
            writer.write(MRP_PLAN_ID, twoLevelCalculation(), LocalDate.of(2026, 9, 20));

            assertThat(results.saved)
                    .as("9/20 기준이면 9/10 발주는 이미 늦었다")
                    .allSatisfy(row -> assertThat(row.getRiskLevel()).isEqualTo(RiskLevel.HIGH));
        }
    }

    @Nested
    @DisplayName("Pegging — 노드를 결과 행 PK로 치환")
    class Pegging {

        @Test
        @DisplayName("하위 품목의 결과 행을 가리킨다")
        void pointsAtComponentResult() {
            writer.write(MRP_PLAN_ID, twoLevelCalculation(), TODAY);

            Long engineResultId = results.idOf(SA_ENGINE, SEP_10);
            assertThat(peggings.saved)
                    .filteredOn(row -> row.getMrpResultId().equals(engineResultId))
                    .hasSize(1);
        }

        @Test
        @DisplayName("최상위 링크는 생산계획 ID를 그대로 가리킨다")
        void demandLinkReferencesProductionPlan() {
            writer.write(MRP_PLAN_ID, twoLevelCalculation(), TODAY);

            MrpPegging root = peggings.saved.stream()
                    .filter(row -> row.getSourceType() == PeggingSourceType.DEMAND)
                    .findFirst()
                    .orElseThrow();

            assertThat(root.getSourceId()).isEqualTo(PLAN_P1);
            assertThat(root.getParentItemId())
                    .as("최상위 수요에는 상위 품목이 없다")
                    .isNull();
        }

        @Test
        @DisplayName("중간 링크는 상위 품목의 결과 행을 가리킨다")
        void itemLinkReferencesParentResult() {
            writer.write(MRP_PLAN_ID, twoLevelCalculation(), TODAY);

            MrpPegging mid = peggings.saved.stream()
                    .filter(row -> row.getSourceType() == PeggingSourceType.ITEM)
                    .findFirst()
                    .orElseThrow();

            assertThat(mid.getSourceId()).isEqualTo(results.idOf(FG_A, SEP_15));
            assertThat(mid.getParentItemId()).isEqualTo(FG_A);
        }

        @Test
        @DisplayName("경로는 최상위 품목에서 시작하는 품목 ID 체인이다")
        void pathIsItemIdChain() {
            writer.write(MRP_PLAN_ID, twoLevelCalculation(), TODAY);

            MrpPegging mid = peggings.saved.stream()
                    .filter(row -> row.getSourceType() == PeggingSourceType.ITEM)
                    .findFirst()
                    .orElseThrow();

            assertThat(mid.getPath()).isEqualTo(FG_A + ">" + SA_ENGINE);
        }

        @Test
        @DisplayName("생산계획은 경로에 넣지 않는다 — source_id에 이미 있다")
        void pathExcludesProductionPlan() {
            writer.write(MRP_PLAN_ID, twoLevelCalculation(), TODAY);

            MrpPegging root = peggings.saved.stream()
                    .filter(row -> row.getSourceType() == PeggingSourceType.DEMAND)
                    .findFirst()
                    .orElseThrow();

            assertThat(root.getPath())
                    .doesNotContain(String.valueOf(PLAN_P1))
                    .isEqualTo(String.valueOf(FG_A));
        }

        @Test
        @DisplayName("★ 결과 행 없는 노드를 만나면 멈춘다 — 근거 없는 발주를 남기지 않는다")
        void failsOnOrphanNode() {
            MrpLine fg = line(FG_A, "FG-A", 0, SEP_15, "100", "100", "100", SEP_10, List.of());
            List<PeggingLink> dangling = List.of(
                    new PeggingLink(PeggingNode.item(FG_A, SEP_15),
                            PeggingNode.item(SA_ENGINE, SEP_10), bd("100")));

            MrpCalculation broken = new MrpCalculation(List.of(fg), dangling, 1);

            assertThatThrownBy(() -> writer.write(MRP_PLAN_ID, broken, TODAY))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("no mrp_result row");
        }
    }

    @Nested
    @DisplayName("예외 행")
    class Exceptions {

        @Test
        @DisplayName("한 줄에 붙은 코드마다 따로 남긴다")
        void expandsEachCode() {
            MrpLine warned = line(FG_A, "FG-A", 0, SEP_15, "100", "100", "100", SEP_10,
                    List.of(MrpExceptionCode.ERR_SC_901, MrpExceptionCode.ERR_SC_902));

            MrpResultWriter.WriteSummary summary = writer.write(
                    MRP_PLAN_ID, new MrpCalculation(List.of(warned), List.of(), 0), TODAY);

            assertThat(summary.exceptionCount()).isEqualTo(2);
            assertThat(exceptions.saved)
                    .extracting(MrpException::getMessageCode)
                    .containsExactly(MrpExceptionCode.ERR_SC_901, MrpExceptionCode.ERR_SC_902);
        }

        @Test
        @DisplayName("메시지 문자열을 함께 저장한다 — 문구가 바뀌어도 과거 회차는 그대로다")
        void storesMessageText() {
            MrpLine warned = line(FG_A, "FG-A", 0, SEP_15, "100", "100", "100", SEP_10,
                    List.of(MrpExceptionCode.ERR_SC_901));

            writer.write(MRP_PLAN_ID, new MrpCalculation(List.of(warned), List.of(), 0), TODAY);

            MrpException saved = exceptions.saved.getFirst();
            assertThat(saved.getMessage()).isEqualTo(MrpExceptionCode.ERR_SC_901.message());
            assertThat(saved.getSeverity()).isEqualTo(MrpSeverity.WARN);
            assertThat(saved.getRequireDate()).isEqualTo(SEP_15);
        }

        @Test
        @DisplayName("예외가 없으면 저장하지 않는다")
        void writesNothingWhenClean() {
            writer.write(MRP_PLAN_ID, twoLevelCalculation(), TODAY);

            assertThat(exceptions.saved).isEmpty();
        }
    }

    // --- 인메모리 저장소 -------------------------------------------------------
    //
    // JPA가 채워주는 PK를 흉내 낸다. Pegging이 그 PK를 가리키므로, 저장 순서와 ID 부여를
    // 재현하지 않으면 이 클래스의 핵심 동작을 검증할 수 없다.

    private static void assignId(Object entity, String field, Long value) {
        try {
            Field f = entity.getClass().getDeclaredField(field);
            f.setAccessible(true);
            f.set(entity, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("failed to assign id", e);
        }
    }

    private static final class FakeResultRepository implements MrpResultRepository {

        private final List<MrpResult> saved = new ArrayList<>();
        private final AtomicLong sequence = new AtomicLong(1000L);

        @Override
        public List<MrpResult> saveAll(List<MrpResult> results) {
            results.forEach(row -> assignId(row, "id", sequence.incrementAndGet()));
            saved.addAll(results);
            return results;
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

        Long idOf(long itemId, LocalDate requireDate) {
            return saved.stream()
                    .filter(r -> r.getItemId() == itemId && r.getRequireDate().equals(requireDate))
                    .map(MrpResult::getId)
                    .findFirst()
                    .orElseThrow();
        }
    }

    private static final class FakePeggingRepository implements MrpPeggingRepository {

        private final List<MrpPegging> saved = new ArrayList<>();

        @Override
        public List<MrpPegging> saveAll(List<MrpPegging> links) {
            saved.addAll(links);
            return links;
        }

        @Override
        public int deleteByPlanId(Long mrpPlanId) {
            int removed = saved.size();
            saved.clear();
            return removed;
        }

        @Override
        public List<MrpPegging> findByResultId(Long mrpResultId) {
            return saved.stream().filter(p -> p.getMrpResultId().equals(mrpResultId)).toList();
        }

        @Override
        public List<MrpPegging> findByProductionPlanId(Long productionPlanId) {
            return saved.stream()
                    .filter(p -> p.getSourceType() == PeggingSourceType.DEMAND
                            && p.getSourceId().equals(productionPlanId))
                    .toList();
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
        public List<MrpException> findByPlanId(Long mrpPlanId) {
            return saved.stream().filter(e -> e.getMrpPlanId().equals(mrpPlanId)).toList();
        }

        @Override
        public int deleteByPlanId(Long mrpPlanId) {
            List<MrpException> doomed = findByPlanId(mrpPlanId);
            saved.removeAll(doomed);
            return doomed.size();
        }
    }
}
