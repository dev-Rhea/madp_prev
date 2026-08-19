package com.madp.domain.master.domain.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("BomCycleValidator — BOM 순환 참조 검증")
class BomCycleValidatorTest {

    private final BomCycleValidator validator = new BomCycleValidator();

    /** 테스트용 인메모리 BOM. DB 없이 그래프만 세운다. */
    private static BomEdgeProvider bom(long... parentChildPairs) {
        if (parentChildPairs.length % 2 != 0) {
            throw new IllegalArgumentException("pairs must be even");
        }
        Map<Long, List<Long>> graph = new HashMap<>();
        for (int i = 0; i < parentChildPairs.length; i += 2) {
            graph.computeIfAbsent(parentChildPairs[i], k -> new ArrayList<>())
                    .add(parentChildPairs[i + 1]);
        }
        return parentItemId -> graph.getOrDefault(parentItemId, List.of());
    }

    @Nested
    @DisplayName("자기 참조")
    class SelfReference {

        @Test
        @DisplayName("자기 자신을 하위 품목으로 등록하면 ERR_SC_021")
        void rejectsSelfReference() {
            assertThatThrownBy(() -> validator.validate(1001L, 1001L, bom()))
                    .isInstanceOf(BomCycleException.class)
                    .satisfies(e -> {
                        BomCycleException ex = (BomCycleException) e;
                        assertThat(ex.errorCode()).isEqualTo("ERR_SC_021");
                        assertThat(ex.isSelfReference()).isTrue();
                        assertThat(ex.cyclePath()).containsExactly(1001L, 1001L);
                    });
        }

        @Test
        @DisplayName("BOM이 비어 있어도 자기 참조는 걸린다")
        void detectedWithoutAnyStoredEdge() {
            assertThat(validator.findCycle(1001L, 1001L, bom())).isPresent();
        }
    }

    @Nested
    @DisplayName("2단계 순환")
    class TwoLevelCycle {

        @Test
        @DisplayName("A→B가 있는 상태에서 B→A를 등록하면 ERR_SC_020")
        void rejectsDirectBackEdge() {
            BomEdgeProvider edges = bom(1001L, 2001L);

            assertThatThrownBy(() -> validator.validate(2001L, 1001L, edges))
                    .isInstanceOf(BomCycleException.class)
                    .satisfies(e -> {
                        BomCycleException ex = (BomCycleException) e;
                        assertThat(ex.errorCode()).isEqualTo("ERR_SC_020");
                        assertThat(ex.isSelfReference()).isFalse();
                        // 2001 → 1001 → 2001
                        assertThat(ex.cyclePath()).containsExactly(2001L, 1001L, 2001L);
                    });
        }
    }

    @Nested
    @DisplayName("다단계 순환")
    class MultiLevelCycle {

        @Test
        @DisplayName("A→B→C가 있는 상태에서 C→A를 등록하면 전체 경로를 반환한다")
        void reportsFullPath() {
            BomEdgeProvider edges = bom(1001L, 2001L, 2001L, 3001L);

            List<Long> cyclePath = validator.findCycle(3001L, 1001L, edges).orElseThrow();

            // 3001 → 1001 → 2001 → 3001
            assertThat(cyclePath).containsExactly(3001L, 1001L, 2001L, 3001L);
            assertThat(cyclePath.get(0)).isEqualTo(cyclePath.get(cyclePath.size() - 1));
        }

        @Test
        @DisplayName("5단계 아래에서 닫히는 순환도 검출한다")
        void detectsDeepCycle() {
            BomEdgeProvider edges = bom(
                    10L, 20L,
                    20L, 30L,
                    30L, 40L,
                    40L, 50L);

            assertThat(validator.findCycle(50L, 10L, edges)).isPresent();
        }

        @Test
        @DisplayName("여러 갈래 중 한 갈래에만 순환이 있어도 검출한다")
        void detectsCycleOnOneBranchOnly() {
            BomEdgeProvider edges = bom(
                    10L, 20L,      // 정상 갈래
                    10L, 30L,
                    30L, 40L,
                    40L, 99L);     // 이 갈래가 99로 돌아온다

            assertThat(validator.findCycle(99L, 10L, edges)).isPresent();
        }
    }

    @Nested
    @DisplayName("정상 구조")
    class ValidStructure {

        @Test
        @DisplayName("순환이 없으면 통과한다")
        void acceptsAcyclicGraph() {
            BomEdgeProvider edges = bom(1001L, 2001L, 2001L, 3001L);

            assertThatCode(() -> validator.validate(1001L, 3001L, edges)).doesNotThrowAnyException();
            assertThat(validator.findCycle(1001L, 3001L, edges)).isEmpty();
        }

        @Test
        @DisplayName("BOM에 아직 없는 신규 품목을 하위로 붙이는 것은 항상 안전하다")
        void acceptsBrandNewChild() {
            BomEdgeProvider edges = bom(1001L, 2001L);

            assertThat(validator.findCycle(2001L, 9999L, edges)).isEmpty();
        }

        @Test
        @DisplayName("동일 자재가 여러 경로로 등장하는 다이아몬드는 순환이 아니다")
        void diamondIsNotCycle() {
            // 10 → 20 → 40, 10 → 30 → 40
            BomEdgeProvider edges = bom(
                    10L, 20L,
                    10L, 30L,
                    20L, 40L,
                    30L, 40L);

            assertThat(validator.findCycle(50L, 10L, edges)).isEmpty();
        }

        @Test
        @DisplayName("다이아몬드가 겹쳐도 방문 메모이제이션 덕분에 지수 폭발하지 않는다")
        void memoizationKeepsDiamondChainLinear() {
            // 각 레벨이 2갈래로 갈라졌다 다시 합쳐지는 구조를 15단 쌓는다.
            // 메모이제이션이 없으면 32768개 경로를 훑는다.
            List<Long> pairs = new ArrayList<>();
            int levels = 15;
            for (int i = 0; i < levels; i++) {
                long hub = 100L + i;
                long nextHub = 100L + i + 1;
                long branchA = 1000L + i * 2;
                long branchB = 1000L + i * 2 + 1;
                pairs.add(hub);
                pairs.add(branchA);
                pairs.add(hub);
                pairs.add(branchB);
                pairs.add(branchA);
                pairs.add(nextHub);
                pairs.add(branchB);
                pairs.add(nextHub);
            }
            long[] flat = pairs.stream().mapToLong(Long::longValue).toArray();
            // 깊이가 30단이므로 maxDepth를 넉넉히 준다
            BomCycleValidator deepValidator = new BomCycleValidator(200);

            assertThat(deepValidator.findCycle(7777L, 100L, bom(flat))).isEmpty();
        }

        @Test
        @DisplayName("하위 품목이 없으면 빈 목록으로 취급한다")
        void treatsNullChildrenAsEmpty() {
            BomEdgeProvider nullReturning = parentItemId -> null;

            assertThat(validator.findCycle(1L, 2L, nullReturning)).isEmpty();
        }
    }

    @Nested
    @DisplayName("깊이 방어")
    class DepthGuard {

        @Test
        @DisplayName("최대 깊이를 넘으면 ERR_SC_027")
        void rejectsTooDeepStructure() {
            BomEdgeProvider edges = bom(10L, 20L, 20L, 30L, 30L, 40L, 40L, 50L);
            BomCycleValidator shallow = new BomCycleValidator(3);

            assertThatThrownBy(() -> shallow.validate(1L, 10L, edges))
                    .isInstanceOf(BomDepthExceededException.class)
                    .satisfies(e -> {
                        BomDepthExceededException ex = (BomDepthExceededException) e;
                        assertThat(ex.errorCode()).isEqualTo("ERR_SC_027");
                        assertThat(ex.maxDepth()).isEqualTo(3);
                    });
        }

        @Test
        @DisplayName("한계 이내면 통과한다")
        void acceptsWithinLimit() {
            BomEdgeProvider edges = bom(10L, 20L, 20L, 30L);
            BomCycleValidator shallow = new BomCycleValidator(3);

            assertThat(shallow.findCycle(1L, 10L, edges)).isEmpty();
        }

        @Test
        @DisplayName("maxDepth는 1 미만일 수 없다")
        void rejectsInvalidMaxDepth() {
            assertThatThrownBy(() -> new BomCycleValidator(0))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("대량 · 비정상 데이터")
    class Robustness {

        @Test
        @DisplayName("10만 단계 체인에서도 StackOverflowError가 나지 않는다")
        void handlesVeryDeepChainWithoutStackOverflow() {
            int depth = 100_000;
            Map<Long, List<Long>> graph = HashMap.newHashMap(depth);
            for (long i = 1; i < depth; i++) {
                graph.put(i, List.of(i + 1));
            }
            BomEdgeProvider edges = parentItemId -> graph.getOrDefault(parentItemId, List.of());
            BomCycleValidator noLimit = new BomCycleValidator(Integer.MAX_VALUE);

            // 체인 끝에서 시작해 1에 도달하지 못하므로 순환 없음
            assertThat(noLimit.findCycle(999_999L, 1L, edges)).isEmpty();
        }

        @Test
        @DisplayName("저장된 데이터에 이미 순환이 있으면 등록 대상과 무관하게 검출한다")
        void detectsPreExistingCycleInStoredData() {
            // 20 → 30 → 20 이 이미 저장되어 있다
            BomEdgeProvider edges = bom(10L, 20L, 20L, 30L, 30L, 20L);

            List<Long> cyclePath = validator.findCycle(1L, 10L, edges).orElseThrow();

            assertThat(cyclePath).containsExactly(20L, 30L, 20L);
        }

        @Test
        @DisplayName("edges가 null이면 NPE")
        void rejectsNullProvider() {
            assertThatThrownBy(() -> validator.findCycle(1L, 2L, null))
                    .isInstanceOf(NullPointerException.class);
        }
    }
}
