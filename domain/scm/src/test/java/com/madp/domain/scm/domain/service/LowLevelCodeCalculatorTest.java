package com.madp.domain.scm.domain.service;

import com.madp.common.api.dto.BomEdge;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("LowLevelCodeCalculator — Low-Level Code 계산")
class LowLevelCodeCalculatorTest {

    private final LowLevelCodeCalculator calculator = new LowLevelCodeCalculator();

    private static List<BomEdge> edges(long... parentChildPairs) {
        if (parentChildPairs.length % 2 != 0) {
            throw new IllegalArgumentException("pairs must be even");
        }
        List<BomEdge> result = new ArrayList<>();
        for (int i = 0; i < parentChildPairs.length; i += 2) {
            result.add(new BomEdge(parentChildPairs[i], parentChildPairs[i + 1]));
        }
        return result;
    }

    @Nested
    @DisplayName("기본 계산")
    class Basics {

        @Test
        @DisplayName("BOM이 없으면 결과도 비어 있다")
        void emptyInput() {
            LlcResult result = calculator.calculate(List.of());

            assertThat(result.itemCount()).isZero();
            assertThat(result.maxLevel()).isZero();
            assertThat(result.itemsByLevel()).isEmpty();
        }

        @Test
        @DisplayName("완제품 하나에 원자재 하나면 0 / 1")
        void singleLevel() {
            LlcResult result = calculator.calculate(edges(10L, 20L));

            assertThat(result.levelOf(10L)).isZero();
            assertThat(result.levelOf(20L)).isEqualTo(1);
            assertThat(result.maxLevel()).isEqualTo(1);
        }

        @Test
        @DisplayName("일렬 체인은 레벨이 순서대로 증가한다")
        void straightChain() {
            LlcResult result = calculator.calculate(edges(10L, 20L, 20L, 30L, 30L, 40L));

            assertThat(result.levelOf(10L)).isZero();
            assertThat(result.levelOf(20L)).isEqualTo(1);
            assertThat(result.levelOf(30L)).isEqualTo(2);
            assertThat(result.levelOf(40L)).isEqualTo(3);
            assertThat(result.maxLevel()).isEqualTo(3);
        }

        @Test
        @DisplayName("BOM에 등장하지 않는 품목도 knownItemIds로 넘기면 레벨 0으로 포함된다")
        void includesStandaloneItems() {
            LlcResult result = calculator.calculate(List.of(77L), edges(10L, 20L));

            assertThat(result.levelOf(77L)).isZero();
            assertThat(result.itemCount()).isEqualTo(3);
        }
    }

    @Nested
    @DisplayName("동일 자재 다중 레벨 등장 — 이 계산기의 존재 이유")
    class SharedComponent {

        @Test
        @DisplayName("같은 자재가 레벨 1과 3에 등장하면 더 깊은 3을 채택한다")
        void takesDeepestLevel() {
            // 100 → 900 (레벨 1 경로)
            // 100 → 200 → 300 → 900 (레벨 3 경로)
            LlcResult result = calculator.calculate(edges(
                    100L, 900L,
                    100L, 200L,
                    200L, 300L,
                    300L, 900L));

            assertThat(result.levelOf(900L))
                    .as("얕은 경로에서 먼저 확정해버리면 깊은 경로의 소요를 놓친다")
                    .isEqualTo(3);
            assertThat(result.maxLevel()).isEqualTo(3);
        }

        @Test
        @DisplayName("간선 입력 순서가 바뀌어도 결과가 같다")
        void orderIndependent() {
            LlcResult forward = calculator.calculate(edges(
                    100L, 900L, 100L, 200L, 200L, 300L, 300L, 900L));
            LlcResult reversed = calculator.calculate(edges(
                    300L, 900L, 200L, 300L, 100L, 200L, 100L, 900L));

            assertThat(reversed.levelByItemId()).isEqualTo(forward.levelByItemId());
        }

        @Test
        @DisplayName("레벨 2와 4에 동시 등장하는 케이스 — 더미 데이터가 반드시 심어야 하는 구조")
        void appearsAtLevelTwoAndFour() {
            // 1 → 2 → 500        (500은 레벨 2)
            // 1 → 3 → 4 → 5 → 500 (500은 레벨 4)
            LlcResult result = calculator.calculate(edges(
                    1L, 2L,
                    2L, 500L,
                    1L, 3L,
                    3L, 4L,
                    4L, 5L,
                    5L, 500L));

            assertThat(result.levelOf(500L)).isEqualTo(4);
        }

        @Test
        @DisplayName("다이아몬드는 양쪽 깊이가 같으므로 그 값이 그대로 나온다")
        void diamond() {
            LlcResult result = calculator.calculate(edges(
                    10L, 20L,
                    10L, 30L,
                    20L, 40L,
                    30L, 40L));

            assertThat(result.levelOf(40L)).isEqualTo(2);
        }

        @Test
        @DisplayName("완제품이 여러 개이고 공용 자재를 공유해도 가장 깊은 값을 잡는다")
        void multipleRootsSharingComponent() {
            // 완제품 1: 1 → 50        (레벨 1)
            // 완제품 2: 2 → 3 → 4 → 50 (레벨 3)
            LlcResult result = calculator.calculate(edges(
                    1L, 50L,
                    2L, 3L,
                    3L, 4L,
                    4L, 50L));

            assertThat(result.levelOf(1L)).isZero();
            assertThat(result.levelOf(2L)).isZero();
            assertThat(result.levelOf(50L)).isEqualTo(3);
        }
    }

    @Nested
    @DisplayName("MRP 처리 순서")
    class ProcessingOrder {

        @Test
        @DisplayName("itemsByLevel은 레벨 오름차순이고 인덱스가 곧 레벨이다")
        void groupsByLevel() {
            LlcResult result = calculator.calculate(edges(
                    10L, 20L,
                    10L, 30L,
                    20L, 40L));

            List<List<Long>> byLevel = result.itemsByLevel();

            assertThat(byLevel).hasSize(3);
            assertThat(byLevel.get(0)).containsExactly(10L);
            assertThat(byLevel.get(1)).containsExactly(20L, 30L);
            assertThat(byLevel.get(2)).containsExactly(40L);
        }

        @Test
        @DisplayName("모든 품목이 정확히 한 레벨에만 들어간다")
        void everyItemAppearsOnce() {
            LlcResult result = calculator.calculate(edges(
                    1L, 2L, 2L, 500L, 1L, 3L, 3L, 4L, 4L, 5L, 5L, 500L));

            long total = result.itemsByLevel().stream().mapToLong(List::size).sum();

            assertThat(total).isEqualTo(result.itemCount());
        }
    }

    @Nested
    @DisplayName("비정상 데이터 방어")
    class Robustness {

        @Test
        @DisplayName("중복 간선이 있어도 결과가 흔들리지 않는다")
        void ignoresDuplicateEdges() {
            LlcResult clean = calculator.calculate(edges(10L, 20L, 20L, 30L));
            LlcResult duplicated = calculator.calculate(edges(
                    10L, 20L, 10L, 20L, 20L, 30L, 20L, 30L, 10L, 20L));

            assertThat(duplicated.levelByItemId()).isEqualTo(clean.levelByItemId());
        }

        @Test
        @DisplayName("순환이 있으면 ERR_SC_906")
        void rejectsCycle() {
            assertThatThrownBy(() -> calculator.calculate(edges(10L, 20L, 20L, 30L, 30L, 10L)))
                    .isInstanceOf(LlcCycleException.class)
                    .satisfies(e -> {
                        LlcCycleException ex = (LlcCycleException) e;
                        assertThat(ex.errorCode()).isEqualTo("ERR_SC_906");
                        assertThat(ex.unresolvedItemIds()).containsExactly(10L, 20L, 30L);
                    });
        }

        @Test
        @DisplayName("자기 참조도 순환으로 잡힌다")
        void rejectsSelfLoop() {
            assertThatThrownBy(() -> calculator.calculate(edges(10L, 10L)))
                    .isInstanceOf(LlcCycleException.class);
        }

        @Test
        @DisplayName("정상 부분과 순환 부분이 섞여 있으면 순환 쪽만 미해소로 보고한다")
        void reportsOnlyCyclicPart() {
            List<BomEdge> mixed = new ArrayList<>(edges(1L, 2L, 2L, 3L));
            mixed.addAll(edges(50L, 60L, 60L, 50L));

            assertThatThrownBy(() -> calculator.calculate(mixed))
                    .isInstanceOf(LlcCycleException.class)
                    .satisfies(e ->
                            assertThat(((LlcCycleException) e).unresolvedItemIds())
                                    .containsExactly(50L, 60L));
        }

        @Test
        @DisplayName("계산에 포함되지 않은 품목을 조회하면 예외")
        void unknownItemLookup() {
            LlcResult result = calculator.calculate(edges(10L, 20L));

            assertThatThrownBy(() -> result.levelOf(999L))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("품목 ID는 양수여야 한다")
        void rejectsNonPositiveItemId() {
            assertThatThrownBy(() -> new BomEdge(0L, 10L))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new BomEdge(10L, -1L))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("규모")
    class Scale {

        @Test
        @DisplayName("10만 단계 체인도 재귀 없이 처리한다")
        void handlesVeryDeepChain() {
            int depth = 100_000;
            List<BomEdge> chain = new ArrayList<>(depth);
            for (long i = 1; i < depth; i++) {
                chain.add(new BomEdge(i, i + 1));
            }

            LlcResult result = calculator.calculate(chain);

            assertThat(result.maxLevel()).isEqualTo(depth - 1);
            assertThat(result.levelOf(depth)).isEqualTo(depth - 1);
        }

        @Test
        @DisplayName("5레벨 · 간선 50만 규모를 처리한다")
        void handlesRealisticVolume() {
            // 레벨별 품목 수를 미리 정해두면 순환이 수학적으로 불가능하다.
            // 더미 데이터 생성기가 쓸 구조를 축소해 그대로 검증한다.
            int[] levelSizes = {2_000, 8_000, 20_000, 30_000, 40_000};
            long[] offsets = new long[levelSizes.length];
            long next = 1;
            for (int i = 0; i < levelSizes.length; i++) {
                offsets[i] = next;
                next += levelSizes[i];
            }

            List<BomEdge> bom = new ArrayList<>(500_000);
            java.util.Random random = new java.util.Random(42);
            for (int level = 0; level < levelSizes.length - 1; level++) {
                for (int i = 0; i < levelSizes[level]; i++) {
                    long parent = offsets[level] + i;
                    for (int c = 0; c < 6; c++) {
                        // 반드시 더 아래 레벨에서만 고른다
                        int childLevel = level + 1 + random.nextInt(levelSizes.length - level - 1);
                        long child = offsets[childLevel] + random.nextInt(levelSizes[childLevel]);
                        bom.add(new BomEdge(parent, child));
                    }
                }
            }

            LlcResult result = calculator.calculate(bom);

            assertThat(result.maxLevel()).isBetween(1, levelSizes.length - 1);
            // 레벨 0 품목은 상위가 없으므로 반드시 LLC 0이다
            assertThat(result.levelOf(offsets[0])).isZero();
        }
    }
}
