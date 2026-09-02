package com.madp.seed;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.withinPercentage;

/**
 * {@code db/verification/seed-verification.sql}이 적어 둔 기대값을 고정한다.
 *
 * <h2>왜 필요한가</h2>
 * 그 SQL은 적재 직후 <b>눈으로</b> 확인하는 쿼리다. 주석에 "20% 내외", "40% 내외" 같은
 * 기대값이 적혀 있는데, 그것을 지키는 장치가 아무 데도 없었다.
 *
 * <p>{@code DummyDataGeneratorTest}는 각 케이스가 <b>존재하는지</b>만 본다. 생성기의
 * 비율 상수가 바뀌어도 그 테스트는 전부 통과한다. 그러면 9/2에 쿼리를 돌렸을 때
 * 숫자가 어긋나도 <b>데이터가 틀린 것인지 기대값이 낡은 것인지 알 수 없다.</b>
 *
 * <p>여기서 비율을 못 박아 두면 그 판단이 필요 없어진다 — 이 테스트가 통과하는 한,
 * 쿼리 결과가 어긋났다면 원인은 적재 쪽이다.
 *
 * <h2>DB가 필요 없는 이유</h2>
 * 검증 쿼리가 세는 것과 같은 것을 생성 결과에서 직접 센다. SQL의 집계를 흉내 내는
 * 것이 아니라 <b>같은 질문을 자료구조에 던지는 것</b>이다.
 *
 * <p>다만 이것이 SQL 자체를 검증하지는 않는다. 쿼리가 실제로 도는지, 컬럼명이 맞는지는
 * 여전히 실행해 봐야 안다.
 */
@DisplayName("seed-verification.sql 기대값")
class SeedVerificationExpectationsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 9, 2);

    /**
     * 1/10 — 품목 1만.
     *
     * <p>1/100(1천)에서는 2% 케이스의 기대 개수가 20건뿐이라 표본 오차가 30%를 넘는다.
     * 그러면 허용 오차를 넓게 잡아야 하고, <b>넓힌 오차가 0까지 통과시켜</b> 테스트가
     * 무의미해진다. 규모를 키워 오차를 좁힌다.
     *
     * <p>레벨 구성은 그대로라 구조 기대값(깊이·타입 분포)은 규모와 무관하게 같다.
     */
    private static final SeedSpec SPEC = SeedSpec.small();

    /**
     * 비율 허용 오차 — <b>상대</b> 20%.
     *
     * <p>절대 오차로 잡으면 안 된다. 0.06을 쓰면 2% 기대값에 대해 <b>0%도 통과한다</b> —
     * "리드타임 미설정이 하나도 없다"를 못 잡는 테스트가 된다.
     *
     * <p>씨앗이 고정(42)이라 결과는 결정적이지만, 여유가 없으면 생성기를 무해하게
     * 손볼 때마다 깨진다. 의도한 비율에서 눈에 띄게 벗어난 것만 잡는다.
     */
    private static final double TOLERANCE_PERCENT = 20.0;

    private static final SeedRows.DataSet DATA =
            new DummyDataGenerator(SPEC, TODAY).generate();

    private static void assertRatio(int actual, int total, double expected, String what) {
        assertThat((double) actual / total)
                .as("%s — %d/%d", what, actual, total)
                .isCloseTo(expected, withinPercentage(TOLERANCE_PERCENT));
    }

    @Nested
    @DisplayName("쿼리 1 — BOM 최대 깊이")
    class MaxDepth {

        /** 재귀 CTE와 같은 것을 센다 — 간선을 따라 내려간 최대 단계 수. */
        private int maxDepth() {
            Map<Long, List<Long>> childrenOf = new HashMap<>();
            for (SeedRows.Bom bom : DATA.boms()) {
                childrenOf.computeIfAbsent(bom.parentItemId(), key -> new java.util.ArrayList<>())
                        .add(bom.childItemId());
            }

            Map<Long, Integer> depthOf = new HashMap<>();
            int deepest = 0;
            for (Long root : childrenOf.keySet()) {
                deepest = Math.max(deepest, depthFrom(root, childrenOf, depthOf));
            }
            return deepest;
        }

        private int depthFrom(long item, Map<Long, List<Long>> childrenOf,
                              Map<Long, Integer> memo) {
            Integer cached = memo.get(item);
            if (cached != null) {
                return cached;
            }
            int deepest = 0;
            for (Long child : childrenOf.getOrDefault(item, List.of())) {
                deepest = Math.max(deepest, 1 + depthFrom(child, childrenOf, memo));
            }
            memo.put(item, deepest);
            return deepest;
        }

        @Test
        @DisplayName("★ 레벨 수 - 1이다 — 쿼리 주석의 \"기본 4\"")
        void matchesLevelCountMinusOne() {
            assertThat(maxDepth())
                    .as("5레벨 구성에서 간선을 최대 4번 따라간다")
                    .isEqualTo(SPEC.levelCount() - 1);
        }

        @Test
        @DisplayName("재귀가 10단계 상한에 걸리지 않는다 — 걸리면 쿼리가 진실을 못 본다")
        void staysUnderTheRecursionCap() {
            assertThat(maxDepth())
                    .as("쿼리 1의 lvl < 10 조건")
                    .isLessThan(10);
        }
    }

    @Nested
    @DisplayName("쿼리 2 — 다중 부모 자재")
    class MultipleParents {

        @Test
        @DisplayName("★ 부모가 3을 넘는 자재가 있다 — 없으면 쿼리가 빈 결과를 준다")
        void itemsWithMoreThanThreeParentsExist() {
            Map<Long, Set<Long>> parentsOf = new HashMap<>();
            for (SeedRows.Bom bom : DATA.boms()) {
                parentsOf.computeIfAbsent(bom.childItemId(), key -> new HashSet<>())
                        .add(bom.parentItemId());
            }

            long overThree = parentsOf.values().stream()
                    .filter(parents -> parents.size() > 3)
                    .count();

            assertThat(overThree)
                    .as("쿼리 2의 HAVING COUNT(DISTINCT parent_item_id) > 3")
                    .isPositive();
        }
    }

    @Nested
    @DisplayName("쿼리 3 — 얕은 경로와 깊은 경로에 동시 등장")
    class CrossLevelItems {

        @Test
        @DisplayName("★ FERT에 직접 물린 ROH가 있다 — LLC가 필요한 바로 그 케이스")
        void fertToRawEdgesExist() {
            Map<Long, String> typeOf = new HashMap<>();
            for (SeedRows.Item item : DATA.items()) {
                typeOf.put(item.itemId(), item.itemType());
            }

            long fertToRaw = DATA.boms().stream()
                    .filter(bom -> "FERT".equals(typeOf.get(bom.parentItemId())))
                    .filter(bom -> "ROH".equals(typeOf.get(bom.childItemId())))
                    .count();

            assertThat(fertToRaw)
                    .as("이게 0이면 LLC를 쓰든 안 쓰든 답이 같아진다 — 증명할 것이 없어진다")
                    .isPositive();
        }

        @Test
        @DisplayName("생성기가 심었다고 보고한 것과 실제 간선이 일치한다")
        void seededCasesMatchTheEdges() {
            Set<Long> children = new HashSet<>();
            for (SeedRows.Bom bom : DATA.boms()) {
                children.add(bom.childItemId());
            }

            assertThat(DATA.seededCases().multiDepthItemIds())
                    .isNotEmpty()
                    .allSatisfy(id -> assertThat(children).contains(id));
        }
    }

    @Nested
    @DisplayName("쿼리 4~6 — 비율")
    class Ratios {

        @Test
        @DisplayName("★ 재고 0인 행이 20% 내외 — 넉넉하면 순소요량이 전부 0이 된다")
        void zeroStockIsAboutTwentyPercent() {
            assertRatio(DATA.seededCases().zeroStockItems(), DATA.inventories().size(),
                    0.20, "쿼리 4의 zero_stock");
        }

        @Test
        @DisplayName("리드타임 미설정이 2% 내외 — ERR_SC_904 경로")
        void nullLeadTimeIsAboutTwoPercent() {
            assertRatio(DATA.seededCases().nullLeadTimeItems(), DATA.items().size(),
                    0.02, "쿼리 5의 null_lead_time");
        }

        @Test
        @DisplayName("리드타임 30일 이상이 10% 내외 — ERR_SC_901 경로")
        void longLeadTimeIsAboutTenPercent() {
            assertRatio(DATA.seededCases().longLeadTimeItems(), DATA.items().size(),
                    0.10, "쿼리 5의 long_lead_time");
        }

        @Test
        @DisplayName("★ 스크랩률이 있는 BOM이 40% 내외 — 전부 0이면 스크랩 계산이 미검증이다")
        void scrapRateIsAboutFortyPercent() {
            assertRatio(DATA.seededCases().scrapRateItems(), DATA.boms().size(),
                    0.40, "쿼리 6의 with_scrap");
        }

        @Test
        @DisplayName("리드타임이 전부 0이 아니다 — 그러면 Lead Time Offsetting이 무의미해진다")
        void leadTimesAreNotAllZero() {
            long positive = DATA.items().stream()
                    .filter(item -> item.leadTimeDays() != null)
                    .filter(item -> item.leadTimeDays() > 0)
                    .count();

            assertThat(positive)
                    .as("Todo가 명시적으로 짚은 조건")
                    .isPositive();
        }
    }

    @Nested
    @DisplayName("쿼리 7 — 품목 타입 분포")
    class TypeDistribution {

        @Test
        @DisplayName("★ 세 타입이 모두 나온다")
        void allThreeTypesArePresent() {
            Set<String> types = new HashSet<>();
            for (SeedRows.Item item : DATA.items()) {
                types.add(item.itemType());
            }

            assertThat(types).containsExactlyInAnyOrder("FERT", "HALB", "ROH");
        }

        @Test
        @DisplayName("최상위만 FERT, 최하위만 ROH다 — 레벨 사전 할당의 결과")
        void typesFollowLevels() {
            Map<String, Integer> countByType = new HashMap<>();
            for (SeedRows.Item item : DATA.items()) {
                countByType.merge(item.itemType(), 1, Integer::sum);
            }

            assertThat(countByType.get("FERT"))
                    .as("레벨 0의 품목 수")
                    .isEqualTo(SPEC.itemsAt(0));
            assertThat(countByType.get("ROH"))
                    .as("가장 깊은 레벨의 품목 수")
                    .isEqualTo(SPEC.itemsAt(SPEC.deepestLevel()));
        }
    }
}
