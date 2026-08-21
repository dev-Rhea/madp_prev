package com.madp.seed;

import com.madp.common.api.dto.BomEdge;
import com.madp.domain.scm.domain.service.LlcResult;
import com.madp.domain.scm.domain.service.LowLevelCodeCalculator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 더미 데이터 생성기 검증.
 *
 * <p><b>SQL 검증 쿼리보다 강한 확인이다.</b> 생성된 BOM을 실제
 * {@link LowLevelCodeCalculator}에 넣어 돌린다 — MRP가 쓰는 그 계산기다.
 * 순환이 있으면 계산기가 예외를 던지고, 다중 깊이 케이스가 없으면 LLC가 전부
 * 나이브한 값으로 나온다.
 */
@DisplayName("DummyDataGenerator — 더미 데이터 생성")
class DummyDataGeneratorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 8, 21);

    /** 테스트용 1/100. 레벨 구조는 그대로 유지된다. */
    private static SeedSpec tiny() {
        return new SeedSpec(0.01, 42L, SeedSpec.FULL_LEVEL_COUNTS, 1L, 1L);
    }

    private static SeedRows.DataSet generate(SeedSpec spec) {
        return new DummyDataGenerator(spec, TODAY).generate();
    }

    private static List<BomEdge> edgesOf(SeedRows.DataSet data) {
        return data.boms().stream()
                .map(b -> new BomEdge(b.parentItemId(), b.childItemId()))
                .toList();
    }

    @Nested
    @DisplayName("순환 불가능성 — 레벨 사전 할당의 결과")
    class NoCycles {

        @Test
        @DisplayName("실제 LLC 계산기가 순환 없이 계산한다")
        void llcCalculatorSucceeds() {
            SeedRows.DataSet data = generate(tiny());

            assertThatCode(() -> new LowLevelCodeCalculator().calculate(edgesOf(data)))
                    .as("순환이 있으면 ERR_SC_906으로 터진다")
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("모든 간선이 상위 레벨 → 하위 레벨 방향이다")
        void everyEdgeGoesDeeper() {
            SeedSpec spec = tiny();
            SeedRows.DataSet data = generate(spec);
            Map<Long, Integer> levelOf = nominalLevels(spec);

            assertThat(data.boms()).allSatisfy(bom ->
                    assertThat(levelOf.get(bom.childItemId()))
                            .as("parent=%d child=%d", bom.parentItemId(), bom.childItemId())
                            .isGreaterThan(levelOf.get(bom.parentItemId())));
        }

        @Test
        @DisplayName("중복 간선이 없다 — UNIQUE 제약에 걸리지 않는다")
        void noDuplicateEdges() {
            SeedRows.DataSet data = generate(tiny());

            Set<String> seen = new HashSet<>();
            assertThat(data.boms()).allSatisfy(bom ->
                    assertThat(seen.add(bom.parentItemId() + ">" + bom.childItemId()))
                            .as("duplicate %d>%d", bom.parentItemId(), bom.childItemId())
                            .isTrue());
        }

        /** ID 구간으로부터 각 품목의 명목 레벨을 복원한다. */
        private Map<Long, Integer> nominalLevels(SeedSpec spec) {
            Map<Long, Integer> levels = new HashMap<>();
            long next = 1;
            for (int level = 0; level < spec.levelCount(); level++) {
                for (int i = 0; i < spec.itemsAt(level); i++) {
                    levels.put(next++, level);
                }
            }
            return levels;
        }
    }

    @Nested
    @DisplayName("LLC 검증 케이스 — 이게 없으면 아무것도 증명되지 않는다")
    class MultiDepthCases {

        @Test
        @DisplayName("동일 자재가 얕은 경로와 깊은 경로에 동시 등장한다")
        void multiDepthItemsExist() {
            SeedRows.DataSet data = generate(tiny());

            assertThat(data.seededCases().multiDepthItemIds())
                    .as("랜덤만 돌리면 이 케이스가 안 나올 수 있어 명시적으로 심는다")
                    .isNotEmpty();
        }

        @Test
        @DisplayName("심어둔 자재의 LLC가 1보다 깊다 — 얕은 경로만 보면 1이 나왔을 값")
        void seededItemsHaveDeepLlc() {
            SeedRows.DataSet data = generate(tiny());
            LlcResult result = new LowLevelCodeCalculator().calculate(edgesOf(data));

            List<Long> seeded = data.seededCases().multiDepthItemIds();
            assertThat(seeded).isNotEmpty();
            assertThat(seeded).allSatisfy(itemId ->
                    assertThat(result.levelOf(itemId))
                            .as("item %d — 완제품에 직결되어 깊이 1로도 나타나지만 "
                                    + "깊은 경로가 있어 LLC는 더 깊어야 한다", itemId)
                            .isGreaterThan(1));
        }

        @Test
        @DisplayName("최대 레벨이 사양의 깊이와 맞는다")
        void maxLevelMatchesSpec() {
            SeedSpec spec = tiny();
            LlcResult result = new LowLevelCodeCalculator().calculate(edgesOf(generate(spec)));

            assertThat(result.maxLevel())
                    .as("5레벨 사양이면 4가 나와야 정상이다")
                    .isEqualTo(spec.deepestLevel());
        }

        @Test
        @DisplayName("레벨별로 품목이 고르게 분포한다 — 한 레벨에 몰리지 않는다")
        void levelsArePopulated() {
            SeedSpec spec = tiny();
            LlcResult result = new LowLevelCodeCalculator().calculate(edgesOf(generate(spec)));

            List<List<Long>> byLevel = result.itemsByLevel();
            assertThat(byLevel).hasSize(spec.levelCount());
            assertThat(byLevel).allSatisfy(level -> assertThat(level).isNotEmpty());
        }
    }

    @Nested
    @DisplayName("의도적으로 심은 케이스")
    class SeededCases {

        @Test
        @DisplayName("재고 0인 품목이 있다 — 없으면 순소요량이 전부 0이 된다")
        void zeroStockExists() {
            SeedRows.SeededCases cases = generate(tiny()).seededCases();

            assertThat(cases.zeroStockItems())
                    .as("재고가 넉넉하면 MRP 결과가 비어버린다")
                    .isPositive();
        }

        @Test
        @DisplayName("리드타임 미설정 품목이 있다 — ERR_SC_904 경로")
        void nullLeadTimeExists() {
            assertThat(generate(tiny()).seededCases().nullLeadTimeItems()).isPositive();
        }

        @Test
        @DisplayName("리드타임 30일 이상 품목이 있다 — ERR_SC_901 경로")
        void longLeadTimeExists() {
            assertThat(generate(tiny()).seededCases().longLeadTimeItems()).isPositive();
        }

        @Test
        @DisplayName("MOQ·배수가 설정된 품목이 있다 — Lot Sizing 검증")
        void lotSizingExists() {
            assertThat(generate(tiny()).seededCases().lotSizingItems()).isPositive();
        }

        @Test
        @DisplayName("스크랩률이 0이 아닌 BOM이 있다")
        void scrapRateExists() {
            assertThat(generate(tiny()).seededCases().scrapRateItems()).isPositive();
        }

        @Test
        @DisplayName("FOQ 품목에는 lotSize가 반드시 있다 — 없으면 등록이 ERR_SC_005로 거부된다")
        void foqAlwaysHasLotSize() {
            SeedRows.DataSet data = generate(tiny());

            assertThat(data.items())
                    .filteredOn(item -> "FOQ".equals(item.lotSizingPolicy()))
                    .isNotEmpty()
                    .allSatisfy(item -> assertThat(item.lotSize()).isNotNull());
        }

        @Test
        @DisplayName("스크랩률이 [0, 1) 범위 안이다 — 벗어나면 ERR_SC_024로 거부된다")
        void scrapRateInRange() {
            assertThat(generate(tiny()).boms()).allSatisfy(bom -> {
                assertThat(bom.scrapRate()).isGreaterThanOrEqualTo(BigDecimal.ZERO);
                assertThat(bom.scrapRate()).isLessThan(BigDecimal.ONE);
            });
        }

        @Test
        @DisplayName("소요량이 항상 양수다 — 0이면 ERR_SC_023")
        void qtyPerUnitIsPositive() {
            assertThat(generate(tiny()).boms())
                    .allSatisfy(bom -> assertThat(bom.qtyPerUnit()).isPositive());
        }
    }

    @Nested
    @DisplayName("결정성과 규모")
    class Determinism {

        @Test
        @DisplayName("같은 시드면 같은 데이터 — 성능 Before/After 비교의 전제")
        void sameSeedSameData() {
            SeedRows.DataSet first = generate(tiny());
            SeedRows.DataSet second = generate(tiny());

            assertThat(second.items()).isEqualTo(first.items());
            assertThat(second.boms()).isEqualTo(first.boms());
            assertThat(second.inventories()).isEqualTo(first.inventories());
        }

        @Test
        @DisplayName("시드가 다르면 데이터가 다르다")
        void differentSeedDiffers() {
            SeedRows.DataSet a = generate(tiny());
            SeedRows.DataSet b = generate(
                    new SeedSpec(0.01, 999L, SeedSpec.FULL_LEVEL_COUNTS, 1L, 1L));

            assertThat(b.boms()).isNotEqualTo(a.boms());
        }

        @Test
        @DisplayName("scale이 품목 수를 줄인다")
        void scaleReducesVolume() {
            SeedRows.DataSet small = generate(tiny());
            SeedRows.DataSet larger = generate(
                    new SeedSpec(0.1, 42L, SeedSpec.FULL_LEVEL_COUNTS, 1L, 1L));

            assertThat(small.items()).hasSize(1_000);
            assertThat(larger.items()).hasSize(10_000);
            assertThat(larger.boms().size()).isGreaterThan(small.boms().size());
        }

        @Test
        @DisplayName("하위 품목 수 상한을 올리면 BOM이 늘어난다 — 문서의 3~8은 33만, 목표 50만은 상한 14")
        void childrenRangeControlsBomVolume() {
            SeedRows.DataSet withDoc = generate(tiny());
            SeedRows.DataSet wider = generate(
                    tiny().withChildren(SeedSpec.DOC_MIN_CHILDREN, SeedSpec.MAX_CHILDREN_FOR_500K));

            assertThat(wider.boms().size())
                    .as("상한을 8에서 14로 올리면 부모당 평균이 5.5에서 8.5로 오른다")
                    .isGreaterThan(withDoc.boms().size());
        }

        @Test
        @DisplayName("하위 품목 수 범위가 뒤집히면 거부한다")
        void rejectsInvalidChildrenRange() {
            assertThatThrownBy(() -> tiny().withChildren(8, 3))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> tiny().withChildren(0, 5))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("scale은 (0, 1] 범위만 허용한다")
        void rejectsInvalidScale() {
            assertThatThrownBy(() ->
                    new SeedSpec(0, 42L, SeedSpec.FULL_LEVEL_COUNTS, 1L, 1L))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() ->
                    new SeedSpec(1.5, 42L, SeedSpec.FULL_LEVEL_COUNTS, 1L, 1L))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("수요계획은 완제품에만 붙는다")
        void demandPlansTargetFinishedGoods() {
            SeedSpec spec = tiny();
            SeedRows.DataSet data = generate(spec);

            Set<Long> finishedGoods = new HashSet<>();
            for (SeedRows.Item item : data.items()) {
                if ("FERT".equals(item.itemType())) {
                    finishedGoods.add(item.itemId());
                }
            }
            assertThat(data.demandPlans())
                    .isNotEmpty()
                    .allSatisfy(plan -> assertThat(finishedGoods).contains(plan.itemId()));
        }
    }

    @Nested
    @DisplayName("CSV 변환")
    class Csv {

        @Test
        @DisplayName("null은 빈 필드가 된다 — COPY CSV가 NULL로 읽는다")
        void nullBecomesEmptyField() {
            assertThat(CopyBulkWriter.csvField(null)).isEmpty();
            assertThat(CopyBulkWriter.csvLine(1L, null, "x")).isEqualTo("1,,x");
        }

        @Test
        @DisplayName("쉼표·따옴표·개행은 인용하고 이스케이프한다 — 안 하면 열이 밀린다")
        void escapesSpecialCharacters() {
            assertThat(CopyBulkWriter.csvField("a,b")).isEqualTo("\"a,b\"");
            assertThat(CopyBulkWriter.csvField("say \"hi\"")).isEqualTo("\"say \"\"hi\"\"\"");
            assertThat(CopyBulkWriter.csvField("line1\nline2")).isEqualTo("\"line1\nline2\"");
        }

        @Test
        @DisplayName("BigDecimal은 지수 표기를 쓰지 않는다 — NUMERIC 파싱이 깨진다")
        void bigDecimalUsesPlainString() {
            assertThat(CopyBulkWriter.csvField(new BigDecimal("1E+3"))).isEqualTo("1000");
            assertThat(CopyBulkWriter.csvField(new BigDecimal("0.0250"))).isEqualTo("0.0250");
        }

        @Test
        @DisplayName("일반 값은 인용하지 않는다")
        void plainValuesAreNotQuoted() {
            assertThat(CopyBulkWriter.csvField("FERT-000001")).isEqualTo("FERT-000001");
            assertThat(CopyBulkWriter.csvField(LocalDate.of(2026, 9, 15))).isEqualTo("2026-09-15");
            assertThat(CopyBulkWriter.csvField(true)).isEqualTo("true");
        }
    }
}
