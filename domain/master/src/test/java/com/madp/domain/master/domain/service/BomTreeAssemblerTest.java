package com.madp.domain.master.domain.service;

import com.madp.domain.master.domain.vo.BomComponentView;
import com.madp.domain.master.domain.vo.BomTreeNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("BomTreeAssembler — BOM 전개")
class BomTreeAssemblerTest {

    private final BomTreeAssembler assembler = new BomTreeAssembler();

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static BomComponentView comp(long childId, String code, String qty) {
        return new BomComponentView(childId, code, code + "-name", bd(qty), BigDecimal.ZERO, "EA", 0);
    }

    /** API 명세서 예시 구조: FG-A → SA-ENGINE(1) → RM-BLOCK(1), RM-BOLT(12) / FG-A → RM-BOLT(4) */
    private static LongFunction<List<BomComponentView>> specExample() {
        Map<Long, List<BomComponentView>> graph = new HashMap<>();
        graph.put(1001L, List.of(
                comp(2001L, "SA-ENGINE", "1"),
                comp(3002L, "RM-BOLT", "4")));
        graph.put(2001L, List.of(
                comp(3001L, "RM-BLOCK", "1"),
                comp(3002L, "RM-BOLT", "12")));
        return BomTreeAssembler.from(graph);
    }

    @Nested
    @DisplayName("정전개")
    class Explode {

        @Test
        @DisplayName("구성이 없으면 빈 트리")
        void noComponents() {
            assertThat(assembler.explode(1L, id -> List.of(), null)).isEmpty();
        }

        @Test
        @DisplayName("API 명세서 예시 구조를 그대로 만든다")
        void documentedExample() {
            List<BomTreeNode> tree = assembler.explode(1001L, specExample(), null);

            assertThat(tree).hasSize(2);

            BomTreeNode engine = tree.get(0);
            assertThat(engine.level()).isEqualTo(1);
            assertThat(engine.itemCode()).isEqualTo("SA-ENGINE");
            assertThat(engine.accumulatedQty()).isEqualByComparingTo("1");
            assertThat(engine.children()).hasSize(2);

            BomTreeNode boltUnderEngine = engine.children().get(1);
            assertThat(boltUnderEngine.level()).isEqualTo(2);
            assertThat(boltUnderEngine.itemCode()).isEqualTo("RM-BOLT");
            assertThat(boltUnderEngine.accumulatedQty()).isEqualByComparingTo("12");

            BomTreeNode boltDirect = tree.get(1);
            assertThat(boltDirect.level()).isEqualTo(1);
            assertThat(boltDirect.accumulatedQty()).isEqualByComparingTo("4");
        }

        @Test
        @DisplayName("누적 소요량은 레벨을 내려가며 곱해진다")
        void accumulatesDownward() {
            Map<Long, List<BomComponentView>> graph = new HashMap<>();
            graph.put(1L, List.of(comp(2L, "A", "3")));
            graph.put(2L, List.of(comp(3L, "B", "5")));
            graph.put(3L, List.of(comp(4L, "C", "2")));

            List<BomTreeNode> tree = assembler.explode(1L, BomTreeAssembler.from(graph), null);

            BomTreeNode a = tree.get(0);
            BomTreeNode b = a.children().get(0);
            BomTreeNode c = b.children().get(0);

            assertThat(a.accumulatedQty()).isEqualByComparingTo("3");
            assertThat(b.accumulatedQty()).isEqualByComparingTo("15");   // 3 x 5
            assertThat(c.accumulatedQty()).isEqualByComparingTo("30");   // 15 x 2
        }

        @Test
        @DisplayName("소수 소요량도 정확히 누적된다")
        void fractionalQty() {
            Map<Long, List<BomComponentView>> graph = new HashMap<>();
            graph.put(1L, List.of(comp(2L, "A", "0.035")));
            graph.put(2L, List.of(comp(3L, "B", "2.5")));

            List<BomTreeNode> tree = assembler.explode(1L, BomTreeAssembler.from(graph), null);

            assertThat(tree.get(0).children().get(0).accumulatedQty())
                    .isEqualByComparingTo("0.0875");
        }

        @Test
        @DisplayName("maxLevel로 전개 깊이를 제한한다")
        void respectsMaxLevel() {
            List<BomTreeNode> tree = assembler.explode(1001L, specExample(), 1);

            assertThat(tree).hasSize(2);
            assertThat(tree.get(0).children())
                    .as("레벨 1까지만 전개한다")
                    .isEmpty();
        }

        @Test
        @DisplayName("상한 이내면 요청 깊이가 그대로 적용된다")
        void clampsToMaxDepth() {
            BomTreeAssembler shallow = new BomTreeAssembler(2, 1000);

            List<BomTreeNode> tree = shallow.explode(1001L, specExample(), 999);

            assertThat(tree.get(0).children()).hasSize(2);
            assertThat(tree.get(0).children().get(0).children())
                    .as("레벨 3에 더 내려갈 구성이 없으므로 상한에 걸리지 않는다")
                    .isEmpty();
        }

        @Test
        @DisplayName("maxLevel이 1 미만이면 거부한다")
        void rejectsInvalidMaxLevel() {
            assertThatThrownBy(() -> assembler.explode(1001L, specExample(), 0))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("동일 자재 다중 레벨 — LLC가 필요한 이유")
    class SharedComponent {

        @Test
        @DisplayName("트리에는 두 노드로 남는다 — 합산하지 않는다")
        void keptSeparateInTree() {
            List<BomTreeNode> tree = assembler.explode(1001L, specExample(), null);

            long boltNodes = tree.stream()
                    .mapToLong(node -> countByItemId(node, 3002L))
                    .sum();

            assertThat(boltNodes)
                    .as("어느 경로에서 얼마가 나왔는지 보여야 한다")
                    .isEqualTo(2);
        }

        @Test
        @DisplayName("평탄화하면 합쳐진다 — 명세서의 '총 16개(12 + 4)'")
        void flattenSumsAcrossLevels() {
            List<BomTreeNode> tree = assembler.explode(1001L, specExample(), null);

            Map<Long, BigDecimal> totals = assembler.flattenTotals(tree);

            assertThat(totals.get(3002L))
                    .as("볼트는 레벨 1에 4개, 레벨 2에 12개")
                    .isEqualByComparingTo("16");
            assertThat(totals.get(2001L)).isEqualByComparingTo("1");
            assertThat(totals.get(3001L)).isEqualByComparingTo("1");
        }

        @Test
        @DisplayName("얕은 레벨만 전개하면 합계가 틀린다 — LLC 없이 계산하면 이 값이 나온다")
        void shallowExplosionUndercounts() {
            Map<Long, BigDecimal> shallow =
                    assembler.flattenTotals(assembler.explode(1001L, specExample(), 1));
            Map<Long, BigDecimal> full =
                    assembler.flattenTotals(assembler.explode(1001L, specExample(), null));

            assertThat(shallow.get(3002L)).isEqualByComparingTo("4");
            assertThat(full.get(3002L)).isEqualByComparingTo("16");
        }

        private long countByItemId(BomTreeNode node, long itemId) {
            long count = node.itemId() == itemId ? 1 : 0;
            for (BomTreeNode child : node.children()) {
                count += countByItemId(child, itemId);
            }
            return count;
        }
    }

    @Nested
    @DisplayName("역전개")
    class WhereUsed {

        @Test
        @DisplayName("상위 품목을 거슬러 올라간다")
        void tracesUpward() {
            Map<Long, List<BomComponentView>> parents = new HashMap<>();
            parents.put(3002L, List.of(comp(2001L, "SA-ENGINE", "12"), comp(1001L, "FG-A", "4")));
            parents.put(2001L, List.of(comp(1001L, "FG-A", "1")));

            List<BomTreeNode> tree =
                    assembler.whereUsed(3002L, BomTreeAssembler.from(parents), null);

            assertThat(tree).hasSize(2);
            assertThat(tree).extracting(BomTreeNode::itemCode)
                    .containsExactly("SA-ENGINE", "FG-A");
            assertThat(tree.get(0).children()).hasSize(1);
            assertThat(tree.get(0).children().get(0).itemCode()).isEqualTo("FG-A");
        }

        @Test
        @DisplayName("아무 데도 안 쓰이면 빈 결과 — 삭제 가능하다는 뜻")
        void notUsed() {
            assertThat(assembler.whereUsed(999L, id -> List.of(), null)).isEmpty();
        }
    }

    @Nested
    @DisplayName("방어")
    class Guards {

        /** 10단 체인. 어떤 상한을 걸어도 그 아래에 더 있다. */
        private LongFunction<List<BomComponentView>> deepChain() {
            Map<Long, List<BomComponentView>> chain = new HashMap<>();
            for (long i = 1; i <= 10; i++) {
                chain.put(i, List.of(comp(i + 1, "I" + i, "1")));
            }
            return BomTreeAssembler.from(chain);
        }

        @Test
        @DisplayName("구조가 방어 한계보다 깊으면 ERR_SC_027 — 잘린 트리를 정상 응답으로 내보내지 않는다")
        void depthGuard() {
            BomTreeAssembler shallow = new BomTreeAssembler(3, 1000);

            assertThatThrownBy(() -> shallow.explode(1L, deepChain(), 99))
                    .isInstanceOf(BomDepthExceededException.class)
                    .satisfies(e -> assertThat(((BomDepthExceededException) e).errorCode())
                            .isEqualTo("ERR_SC_027"));
        }

        @Test
        @DisplayName("maxLevel을 지정하지 않아도 상한에 걸리면 예외다")
        void depthGuardWithoutRequestedLevel() {
            BomTreeAssembler shallow = new BomTreeAssembler(3, 1000);

            assertThatThrownBy(() -> shallow.explode(1L, deepChain(), null))
                    .isInstanceOf(BomDepthExceededException.class);
        }

        @Test
        @DisplayName("사용자가 얕게 요청한 절단은 예외가 아니다 — 의도된 축약이다")
        void requestedTruncationIsNotAnError() {
            BomTreeAssembler shallow = new BomTreeAssembler(10, 1000);

            List<BomTreeNode> tree = shallow.explode(1L, deepChain(), 2);

            assertThat(tree).hasSize(1);
            assertThat(tree.get(0).children()).hasSize(1);
            assertThat(tree.get(0).children().get(0).children()).isEmpty();
        }

        @Test
        @DisplayName("결과 행 수가 상한을 넘으면 ERR_SC_027 — 순환이 아니어도 전개는 폭발한다")
        void rowGuard() {
            Map<Long, List<BomComponentView>> wide = new HashMap<>();
            List<BomComponentView> children = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                children.add(comp(100L + i, "C" + i, "1"));
            }
            wide.put(1L, children);
            for (int i = 0; i < 8; i++) {
                List<BomComponentView> grand = new ArrayList<>();
                for (int j = 0; j < 8; j++) {
                    grand.add(comp(1000L + i * 8 + j, "G" + i + "-" + j, "1"));
                }
                wide.put(100L + i, grand);
            }
            BomTreeAssembler capped = new BomTreeAssembler(20, 20);

            assertThatThrownBy(() -> capped.explode(1L, BomTreeAssembler.from(wide), null))
                    .isInstanceOf(BomExplosionTooLargeException.class)
                    .satisfies(e -> assertThat(((BomExplosionTooLargeException) e).maxRows())
                            .isEqualTo(20));
        }

        @Test
        @DisplayName("소요량이 0 이하인 구성은 만들 수 없다")
        void rejectsNonPositiveQty() {
            assertThatThrownBy(() ->
                    new BomComponentView(1L, "C", "n", BigDecimal.ZERO, null, "EA", 0))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("null 구성 목록은 빈 목록으로 취급한다")
        void nullComponentsAreEmpty() {
            assertThat(assembler.explode(1L, id -> null, null)).isEmpty();
        }

        @Test
        @DisplayName("트리와 자식 목록은 불변이다")
        void immutable() {
            List<BomTreeNode> tree = assembler.explode(1001L, specExample(), null);

            assertThatThrownBy(() -> tree.get(0).children().clear())
                    .isInstanceOf(UnsupportedOperationException.class);
        }

        @Test
        @DisplayName("노드 수를 센다")
        void countsNodes() {
            List<BomTreeNode> tree = assembler.explode(1001L, specExample(), null);

            assertThat(tree.stream().mapToInt(BomTreeNode::size).sum()).isEqualTo(4);
        }
    }
}
