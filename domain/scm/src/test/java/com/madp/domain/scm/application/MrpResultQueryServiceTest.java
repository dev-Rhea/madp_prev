package com.madp.domain.scm.application;

import com.madp.common.api.ItemQueryPort;
import com.madp.common.api.dto.ItemInfo;
import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.common.web.response.CursorResponse;
import com.madp.domain.scm.api.dto.MrpDtos.MrpResultDetail;
import com.madp.domain.scm.api.dto.MrpDtos.MrpResultSummary;
import com.madp.domain.scm.api.dto.MrpDtos.PeggingResponse;
import com.madp.domain.scm.domain.entity.MrpException;
import com.madp.domain.scm.domain.entity.MrpPegging;
import com.madp.domain.scm.domain.entity.MrpPlan;
import com.madp.domain.scm.domain.entity.MrpResult;
import com.madp.domain.scm.domain.repository.MrpQueryRepository;
import com.madp.domain.scm.domain.vo.MrpExecutionSearchCondition;
import com.madp.domain.scm.domain.vo.MrpLine;
import com.madp.domain.scm.domain.vo.MrpResultCursor;
import com.madp.domain.scm.domain.vo.MrpResultSearchCondition;
import com.madp.domain.scm.domain.vo.MrpSeverity;
import com.madp.domain.scm.domain.vo.OrderType;
import com.madp.domain.scm.domain.vo.PeggingLink;
import com.madp.domain.scm.domain.vo.PeggingNode;
import com.madp.domain.scm.domain.vo.RiskLevel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * MRP 결과 조회 검증.
 *
 * <p>핵심은 두 가지다 — <b>커서가 행을 빠뜨리거나 겹치지 않는가</b>, 그리고
 * <b>저장된 품목 ID 경로가 코드로 제대로 풀리는가</b>.
 */
@DisplayName("MrpResultQueryService — MRP 결과 조회")
class MrpResultQueryServiceTest {

    private static final long PLAN_ID = 7L;
    private static final long FG_A = 1001L;
    private static final long SA_ENGINE = 2001L;
    private static final long RM_BOLT = 3002L;
    private static final long PRODUCTION_PLAN = 501L;

    private FakeQueryRepository repository;
    private MrpResultQueryService service;

    @BeforeEach
    void setUp() {
        repository = new FakeQueryRepository();
        service = new MrpResultQueryService(repository, new StubItemQueryPort());
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static void assignId(Object entity, Long value) {
        try {
            Field field = entity.getClass().getDeclaredField("id");
            field.setAccessible(true);
            field.set(entity, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("failed to assign id", e);
        }
    }

    private static MrpResult result(long id, long itemId, String code, String type,
                                    LocalDate requireDate) {
        MrpLine line = new MrpLine(itemId, code, type, 0, requireDate,
                bd("100"), bd("102"), bd("10"), bd("4"), bd("5"), bd("3"),
                bd("96"), LotSizingPolicy.FOQ, bd("50"), bd("100"),
                requireDate.minusDays(5), OrderType.PO, 5, List.of());

        MrpResult row = MrpResult.of(PLAN_ID, line, RiskLevel.MEDIUM, 3);
        assignId(row, id);
        return row;
    }

    private static MrpPegging pegging(long id, long resultId, PeggingNode source,
                                      String path, String qty) {
        PeggingLink link = new PeggingLink(source,
                PeggingNode.item(RM_BOLT, LocalDate.of(2026, 9, 10)), bd(qty));
        Long sourceId = source.isDemandRoot() ? source.referenceId() : 9000L;
        Long parentItemId = source.isDemandRoot() ? null : source.itemId();

        MrpPegging row = MrpPegging.of(resultId, link, sourceId, parentItemId, path, 3);
        assignId(row, id);
        return row;
    }

    @Nested
    @DisplayName("목록 — 커서 페이징")
    class Listing {

        /** 9/10에 3건, 9/11에 2건. 같은 날짜 안에서 페이지가 갈리는 상황을 만든다. */
        private void givenFiveResults() {
            LocalDate sep10 = LocalDate.of(2026, 9, 10);
            LocalDate sep11 = LocalDate.of(2026, 9, 11);
            repository.results.add(result(1L, FG_A, "FG-A", "FERT", sep10));
            repository.results.add(result(2L, SA_ENGINE, "SA-ENGINE", "HALB", sep10));
            repository.results.add(result(3L, RM_BOLT, "RM-BOLT", "ROH", sep10));
            repository.results.add(result(4L, FG_A, "FG-A", "FERT", sep11));
            repository.results.add(result(5L, SA_ENGINE, "SA-ENGINE", "HALB", sep11));
        }

        @Test
        @DisplayName("첫 페이지에 다음 커서가 붙는다")
        void firstPageHasCursor() {
            givenFiveResults();

            CursorResponse<MrpResultSummary> page = service.searchResults(
                    MrpResultSearchCondition.ofPlan(PLAN_ID), null, 2);

            assertThat(page.content()).hasSize(2);
            assertThat(page.hasNext()).isTrue();
            assertThat(page.nextCursor()).isNotBlank();
        }

        @Test
        @DisplayName("★ 같은 날짜 안에서도 행이 빠지거나 겹치지 않는다")
        void pagesCoverEveryRowExactlyOnce() {
            givenFiveResults();

            List<Long> collected = new ArrayList<>();
            String cursor = null;
            do {
                CursorResponse<MrpResultSummary> page = service.searchResults(
                        MrpResultSearchCondition.ofPlan(PLAN_ID), cursor, 2);
                page.content().forEach(row -> collected.add(row.mrpResultId()));
                cursor = page.nextCursor();
            } while (cursor != null);

            assertThat(collected)
                    .as("9/10에 3건이 있어 두 번째 페이지가 날짜 중간에서 시작한다")
                    .containsExactly(1L, 2L, 3L, 4L, 5L);
        }

        @Test
        @DisplayName("마지막 페이지에는 커서가 없다")
        void lastPageHasNoCursor() {
            givenFiveResults();

            CursorResponse<MrpResultSummary> page = service.searchResults(
                    MrpResultSearchCondition.ofPlan(PLAN_ID), null, 10);

            assertThat(page.content()).hasSize(5);
            assertThat(page.hasNext()).isFalse();
        }

        @Test
        @DisplayName("한 건 더 읽어 판정할 뿐 그 건은 내보내지 않는다")
        void doesNotLeakTheProbeRow() {
            givenFiveResults();

            CursorResponse<MrpResultSummary> page = service.searchResults(
                    MrpResultSearchCondition.ofPlan(PLAN_ID), null, 3);

            assertThat(page.content()).hasSize(3);
            assertThat(repository.lastLimit)
                    .as("다음 페이지 유무를 알려면 limit+1을 읽어야 한다")
                    .isEqualTo(4);
        }

        @Test
        @DisplayName("망가진 커서는 ERR_SC_067")
        void rejectsBrokenCursor() {
            assertThatThrownBy(() -> service.searchResults(
                    MrpResultSearchCondition.ofPlan(PLAN_ID), "!!not-base64!!", 10))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).errorCode())
                    .isEqualTo(ErrorCode.ERR_SC_067);
        }

        @Test
        @DisplayName("size가 상한을 넘으면 잘린다")
        void clampsPageSize() {
            givenFiveResults();

            service.searchResults(MrpResultSearchCondition.ofPlan(PLAN_ID), null, 100_000);

            assertThat(repository.lastLimit).isEqualTo(501);
        }

        @Test
        @DisplayName("기간이 뒤집히면 ERR_SC_066")
        void rejectsInvertedPeriod() {
            assertThatThrownBy(() -> new MrpResultSearchCondition(
                    PLAN_ID, null, LocalDate.of(2026, 9, 30), LocalDate.of(2026, 9, 1),
                    null, null))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).errorCode())
                    .isEqualTo(ErrorCode.ERR_SC_066);
        }
    }

    @Nested
    @DisplayName("커서 인코딩")
    class Cursor {

        @Test
        @DisplayName("왕복해도 값이 보존된다")
        void roundTrips() {
            MrpResultCursor original = new MrpResultCursor(LocalDate.of(2026, 9, 15), 7001L);

            assertThat(MrpResultCursor.decode(original.encode())).isEqualTo(original);
        }

        @Test
        @DisplayName("빈 값은 첫 페이지를 뜻한다")
        void blankMeansFirstPage() {
            assertThat(MrpResultCursor.decode(null)).isNull();
            assertThat(MrpResultCursor.decode("  ")).isNull();
        }

        @Test
        @DisplayName("URL에 그대로 실을 수 있어야 한다")
        void isUrlSafe() {
            String encoded = new MrpResultCursor(LocalDate.of(2026, 12, 31), 999L).encode();

            assertThat(encoded).doesNotContain("+", "/", "=");
        }
    }

    @Nested
    @DisplayName("상세")
    class Detail {

        @Test
        @DisplayName("계산 구성 요소를 전부 노출한다 — 이 응답으로 검산이 되어야 한다")
        void exposesEveryComponent() {
            repository.results.add(
                    result(1L, RM_BOLT, "RM-BOLT", "ROH", LocalDate.of(2026, 9, 15)));

            MrpResultDetail detail = service.findResult(1L);

            assertThat(detail.calculation().grossRequirement()).isEqualByComparingTo("100");
            assertThat(detail.calculation().scrapAdjusted()).isEqualByComparingTo("102");
            assertThat(detail.calculation().onHand()).isEqualByComparingTo("10");
            assertThat(detail.calculation().projectedOnHand()).isEqualByComparingTo("4");
            assertThat(detail.calculation().scheduledReceipt()).isEqualByComparingTo("5");
            assertThat(detail.calculation().safetyStock()).isEqualByComparingTo("3");
            assertThat(detail.calculation().netRequirement()).isEqualByComparingTo("96");
            assertThat(detail.calculation().lotSizingPolicy()).isEqualTo(LotSizingPolicy.FOQ);
            assertThat(detail.calculation().lotSize()).isEqualByComparingTo("50");
            assertThat(detail.calculation().plannedOrderQty()).isEqualByComparingTo("100");
            assertThat(detail.leadTimeDays()).isEqualTo(5);
        }

        @Test
        @DisplayName("식이 실제로 맞아떨어진다 — 현재고가 아니라 넘겨받은 가용재고로")
        void formulaChecksOut() {
            repository.results.add(
                    result(1L, RM_BOLT, "RM-BOLT", "ROH", LocalDate.of(2026, 9, 15)));

            var calc = service.findResult(1L).calculation();

            // 픽스처는 현재고(10)와 가용재고(4)를 일부러 다르게 둔다. onHand로 빼면 90이 되어 틀린다
            assertThat(calc.scrapAdjusted()
                    .subtract(calc.projectedOnHand())
                    .subtract(calc.scheduledReceipt())
                    .add(calc.safetyStock()))
                    .isEqualByComparingTo(calc.netRequirement());
        }

        @Test
        @DisplayName("저장된 위험도를 그대로 돌려준다 — 조회 시점에 재판정하지 않는다")
        void doesNotRecomputeRisk() {
            repository.results.add(
                    result(1L, RM_BOLT, "RM-BOLT", "ROH", LocalDate.of(2020, 1, 1)));

            assertThat(service.findResult(1L).riskLevel())
                    .as("발주일이 한참 지났어도 저장된 MEDIUM이 유지된다")
                    .isEqualTo(RiskLevel.MEDIUM);
        }

        @Test
        @DisplayName("없는 결과는 ERR_SC_064")
        void missingResult() {
            assertThatThrownBy(() -> service.findResult(999L))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).errorCode())
                    .isEqualTo(ErrorCode.ERR_SC_064);
        }
    }

    @Nested
    @DisplayName("Pegging")
    class Pegging {

        private void givenBoltPegging() {
            repository.results.add(
                    result(70L, RM_BOLT, "RM-BOLT", "ROH", LocalDate.of(2026, 9, 10)));
            repository.peggings.add(pegging(1L, 70L,
                    PeggingNode.demand(PRODUCTION_PLAN, LocalDate.of(2026, 9, 15)),
                    String.valueOf(FG_A), "400"));
            repository.peggings.add(pegging(2L, 70L,
                    PeggingNode.item(SA_ENGINE, LocalDate.of(2026, 9, 10)),
                    FG_A + ">" + SA_ENGINE, "1200"));
        }

        @Test
        @DisplayName("★ 경로가 품목 코드로 풀린다")
        void resolvesPathToItemCodes() {
            givenBoltPegging();

            PeggingResponse response = service.findPegging(70L);

            assertThat(response.pegging())
                    .extracting(entry -> entry.path())
                    .containsExactly(
                            List.of("FG-A"),
                            List.of("FG-A", "SA-ENGINE"));
        }

        @Test
        @DisplayName("출처 종류가 명세서 표기로 나간다")
        void usesSpecSourceTypeLabels() {
            givenBoltPegging();

            assertThat(service.findPegging(70L).pegging())
                    .extracting(entry -> entry.sourceType())
                    .containsExactly("PRODUCTION_PLAN", "MRP");
        }

        @Test
        @DisplayName("기여 수량 합계를 함께 준다 — 총소요량과 대조하는 값이다")
        void sumsContributions() {
            givenBoltPegging();

            assertThat(service.findPegging(70L).totalPeggedQty())
                    .isEqualByComparingTo("1600");
        }

        @Test
        @DisplayName("경로 품목을 한 번에 조회한다 — 줄마다 읽으면 N+1이다")
        void resolvesItemsInOneCall() {
            givenBoltPegging();
            StubItemQueryPort port = new StubItemQueryPort();
            new MrpResultQueryService(repository, port).findPegging(70L);

            assertThat(port.batchCalls).isEqualTo(1);
        }

        @Test
        @DisplayName("코드를 못 찾은 품목은 ID로 남는다 — 단계를 없애지 않는다")
        void keepsUnknownItemsInPath() {
            repository.results.add(
                    result(70L, RM_BOLT, "RM-BOLT", "ROH", LocalDate.of(2026, 9, 10)));
            repository.peggings.add(pegging(1L, 70L,
                    PeggingNode.item(SA_ENGINE, LocalDate.of(2026, 9, 10)),
                    "88888>" + SA_ENGINE, "100"));

            assertThat(service.findPegging(70L).pegging().getFirst().path())
                    .containsExactly("88888", "SA-ENGINE");
        }

        @Test
        @DisplayName("Pegging이 없어도 빈 목록으로 응답한다")
        void emptyPeggingIsNotAnError() {
            repository.results.add(
                    result(70L, RM_BOLT, "RM-BOLT", "ROH", LocalDate.of(2026, 9, 10)));

            PeggingResponse response = service.findPegging(70L);

            assertThat(response.pegging()).isEmpty();
            assertThat(response.totalPeggedQty()).isEqualByComparingTo("0");
        }
    }

    // --- 테스트 대역 -----------------------------------------------------------

    /** 커서 조건과 정렬을 메모리에서 재현한다. 페이지 경계 검증이 목적이다. */
    private static final class FakeQueryRepository implements MrpQueryRepository {

        private final List<MrpResult> results = new ArrayList<>();
        private final List<MrpPegging> peggings = new ArrayList<>();
        private final List<MrpException> exceptions = new ArrayList<>();
        private final List<MrpPlan> plans = new ArrayList<>();
        private int lastLimit;

        @Override
        public List<MrpResult> searchResults(MrpResultSearchCondition condition,
                                             MrpResultCursor cursor, int limit) {
            this.lastLimit = limit;
            return results.stream()
                    .filter(row -> condition.mrpPlanId() == null
                            || condition.mrpPlanId().equals(row.getMrpPlanId()))
                    .filter(row -> condition.itemType() == null
                            || condition.itemType().equals(row.getItemType()))
                    .filter(row -> afterCursor(row, cursor))
                    .sorted(Comparator.comparing(MrpResult::getRequireDate)
                            .thenComparing(MrpResult::getId))
                    .limit(limit)
                    .toList();
        }

        private static boolean afterCursor(MrpResult row, MrpResultCursor cursor) {
            if (cursor == null) {
                return true;
            }
            if (row.getRequireDate().isAfter(cursor.requireDate())) {
                return true;
            }
            return row.getRequireDate().equals(cursor.requireDate())
                    && row.getId() > cursor.mrpResultId();
        }

        @Override
        public Optional<MrpResult> findResultById(Long mrpResultId) {
            return results.stream().filter(r -> r.getId().equals(mrpResultId)).findFirst();
        }

        @Override
        public List<MrpPegging> findPeggingByResultId(Long mrpResultId) {
            return peggings.stream()
                    .filter(p -> p.getMrpResultId().equals(mrpResultId))
                    .toList();
        }

        @Override
        public List<MrpException> searchExceptions(Long mrpPlanId, MrpSeverity severity) {
            return exceptions.stream()
                    .filter(e -> mrpPlanId == null || mrpPlanId.equals(e.getMrpPlanId()))
                    .filter(e -> severity == null || severity == e.getSeverity())
                    .toList();
        }

        @Override
        public List<MrpPlan> searchExecutions(MrpExecutionSearchCondition condition, int limit) {
            return plans.stream().limit(limit).toList();
        }
    }

    /** 품목 코드만 돌려준다. 배치 호출 횟수를 세어 N+1을 잡는다. */
    private static final class StubItemQueryPort implements ItemQueryPort {

        private int batchCalls;

        @Override
        public Optional<ItemInfo> findById(long itemId) {
            return findAllByIds(List.of(itemId)).stream().findFirst();
        }

        @Override
        public List<ItemInfo> findAllByIds(List<Long> itemIds) {
            batchCalls++;
            return itemIds.stream().map(StubItemQueryPort::known)
                    .filter(java.util.Objects::nonNull)
                    .toList();
        }

        @Override
        public boolean exists(long itemId) {
            return known(itemId) != null;
        }

        private static ItemInfo known(long itemId) {
            String code = switch ((int) itemId) {
                case (int) FG_A -> "FG-A";
                case (int) SA_ENGINE -> "SA-ENGINE";
                case (int) RM_BOLT -> "RM-BOLT";
                default -> null;
            };
            if (code == null) {
                return null;
            }
            return new ItemInfo(itemId, code, code, "ROH", "EA", 1L, 5,
                    LotSizingPolicy.L4L, null, null, null, null, null, null, false);
        }
    }
}
