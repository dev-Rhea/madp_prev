package com.madp.domain.scm.domain.service;

import com.madp.domain.scm.domain.vo.PeggingLink;
import com.madp.domain.scm.domain.vo.PeggingNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("PeggingRecorder — 소요 발생 근거 역추적")
class PeggingRecorderTest {

    private static final LocalDate D = LocalDate.of(2026, 9, 15);

    private final PeggingRecorder recorder = new PeggingRecorder();

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static PeggingNode plan(long id) {
        return PeggingNode.demand(id, D);
    }

    private static PeggingNode item(long id) {
        return PeggingNode.item(id, D);
    }

    @Nested
    @DisplayName("기록")
    class Recording {

        @Test
        @DisplayName("출처와 수량을 함께 남긴다")
        void recordsSourceAndQuantity() {
            recorder.record(plan(1), item(100), bd("8000"));

            assertThat(recorder.linkCount()).isEqualTo(1);
            PeggingLink link = recorder.links().get(0);
            assertThat(link.source()).isEqualTo(plan(1));
            assertThat(link.component()).isEqualTo(item(100));
            assertThat(link.quantity()).isEqualByComparingTo("8000");
        }

        @Test
        @DisplayName("같은 조합이 여러 번 나오면 합산한다")
        void mergesRepeatedContributions() {
            recorder.record(plan(1), item(100), bd("3000"));
            recorder.record(plan(1), item(100), bd("5000"));

            assertThat(recorder.linkCount()).isEqualTo(1);
            assertThat(recorder.totalPeggedQuantity(item(100))).isEqualByComparingTo("8000");
        }

        @Test
        @DisplayName("수량 0 이하는 기록하지 않는다")
        void skipsNonPositive() {
            recorder.record(plan(1), item(100), BigDecimal.ZERO);
            recorder.record(plan(1), item(100), bd("-5"));

            assertThat(recorder.isEmpty()).isTrue();
        }

        @Test
        @DisplayName("같은 품목이라도 소요일이 다르면 별개의 소요다")
        void dateIsPartOfIdentity() {
            PeggingNode sep10 = PeggingNode.item(100, LocalDate.of(2026, 9, 10));
            PeggingNode sep20 = PeggingNode.item(100, LocalDate.of(2026, 9, 20));

            recorder.record(plan(1), sep10, bd("100"));
            recorder.record(plan(1), sep20, bd("200"));

            assertThat(recorder.linkCount()).isEqualTo(2);
            assertThat(recorder.totalPeggedQuantity(sep10)).isEqualByComparingTo("100");
            assertThat(recorder.totalPeggedQuantity(sep20)).isEqualByComparingTo("200");
        }

        @Test
        @DisplayName("링크 목록은 불변이다")
        void linksAreImmutable() {
            recorder.record(plan(1), item(100), bd("10"));

            assertThatThrownBy(() -> recorder.links().clear())
                    .isInstanceOf(UnsupportedOperationException.class);
        }
    }

    @Nested
    @DisplayName("직접 출처 조회")
    class DirectSources {

        @Test
        @DisplayName("여러 계획이 같은 자재를 요구하면 각각 남는다")
        void multipleSources() {
            recorder.record(plan(1), item(100), bd("8000"));
            recorder.record(plan(2), item(100), bd("4000"));

            assertThat(recorder.directSourcesOf(item(100)))
                    .extracting(PeggingLink::source)
                    .containsExactlyInAnyOrder(plan(1), plan(2));
            assertThat(recorder.totalPeggedQuantity(item(100))).isEqualByComparingTo("12000");
        }

        @Test
        @DisplayName("기록이 없으면 빈 목록")
        void noSources() {
            assertThat(recorder.directSourcesOf(item(999))).isEmpty();
            assertThat(recorder.totalPeggedQuantity(item(999))).isEqualByComparingTo("0");
        }
    }

    @Nested
    @DisplayName("최상위 수요까지 역추적")
    class TraceToRoots {

        @Test
        @DisplayName("한 단계 — 계획이 곧 뿌리다")
        void singleLevel() {
            recorder.record(plan(1), item(100), bd("8000"));
            recorder.record(plan(2), item(100), bd("4000"));

            Map<PeggingNode, BigDecimal> roots = recorder.traceToRoots(item(100));

            assertThat(roots).hasSize(2);
            assertThat(roots.get(plan(1))).isEqualByComparingTo("8000");
            assertThat(roots.get(plan(2))).isEqualByComparingTo("4000");
        }

        @Test
        @DisplayName("중간 품목을 타고 올라간다")
        void throughIntermediateItem() {
            // 계획 1 → 반제품 50 (50개) → 볼트 100 (100개)
            recorder.record(plan(1), item(50), bd("50"));
            recorder.record(item(50), item(100), bd("100"));

            Map<PeggingNode, BigDecimal> roots = recorder.traceToRoots(item(100));

            assertThat(roots).hasSize(1);
            assertThat(roots.get(plan(1)))
                    .as("상위 수량 50이 아니라 실제 소요 100이 귀속되어야 한다")
                    .isEqualByComparingTo("100");
        }

        @Test
        @DisplayName("★ 중간 품목의 출처가 여러 개면 비율로 배분한다")
        void allocatesProportionally() {
            // 반제품 50의 소요 50개가 P1(30) + P2(20)에서 왔고,
            // 그 반제품이 볼트 100개를 만든다
            recorder.record(plan(1), item(50), bd("30"));
            recorder.record(plan(2), item(50), bd("20"));
            recorder.record(item(50), item(100), bd("100"));

            Map<PeggingNode, BigDecimal> roots = recorder.traceToRoots(item(100));

            assertThat(roots.get(plan(1)))
                    .as("100 x 30/50 = 60. 상위 수량 30을 그대로 물려주면 틀린다")
                    .isEqualByComparingTo("60");
            assertThat(roots.get(plan(2))).isEqualByComparingTo("40");
        }

        @Test
        @DisplayName("귀속 수량의 합은 원래 소요량과 같다")
        void conservesTotal() {
            recorder.record(plan(1), item(50), bd("30"));
            recorder.record(plan(2), item(50), bd("20"));
            recorder.record(item(50), item(100), bd("100"));
            recorder.record(plan(3), item(100), bd("25"));

            Map<PeggingNode, BigDecimal> roots = recorder.traceToRoots(item(100));

            BigDecimal sum = roots.values().stream()
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            assertThat(sum).isEqualByComparingTo(recorder.totalPeggedQuantity(item(100)));
            assertThat(sum).isEqualByComparingTo("125");
        }

        @Test
        @DisplayName("3단계를 거쳐도 비율이 누적 적용된다")
        void threeLevels() {
            // P1(60) + P2(40) → 조립품 10 (100개)
            // 조립품 10 → 반제품 20 (200개)
            // 반제품 20 → 볼트 30 (600개)
            recorder.record(plan(1), item(10), bd("60"));
            recorder.record(plan(2), item(10), bd("40"));
            recorder.record(item(10), item(20), bd("200"));
            recorder.record(item(20), item(30), bd("600"));

            Map<PeggingNode, BigDecimal> roots = recorder.traceToRoots(item(30));

            assertThat(roots.get(plan(1))).isEqualByComparingTo("360");   // 600 x 0.6
            assertThat(roots.get(plan(2))).isEqualByComparingTo("240");   // 600 x 0.4
        }

        @Test
        @DisplayName("다이아몬드 — 같은 뿌리에 여러 경로로 도달하면 합산한다")
        void diamondMergesAtRoot() {
            // P1 → 조립품 A, 조립품 B 를 모두 만들고
            // A, B 둘 다 볼트를 쓴다
            recorder.record(plan(1), item(10), bd("100"));
            recorder.record(plan(1), item(20), bd("100"));
            recorder.record(item(10), item(99), bd("300"));
            recorder.record(item(20), item(99), bd("200"));

            Map<PeggingNode, BigDecimal> roots = recorder.traceToRoots(item(99));

            assertThat(roots).hasSize(1);
            assertThat(roots.get(plan(1))).isEqualByComparingTo("500");
        }

        @Test
        @DisplayName("상위 기록이 없는 중간 품목은 그 자체를 뿌리로 본다 — 정보를 버리지 않는다")
        void orphanIntermediateBecomesRoot() {
            recorder.record(item(50), item(100), bd("100"));

            Map<PeggingNode, BigDecimal> roots = recorder.traceToRoots(item(100));

            assertThat(roots).hasSize(1);
            assertThat(roots.get(item(50))).isEqualByComparingTo("100");
        }

        @Test
        @DisplayName("기록이 없으면 빈 결과")
        void noRecords() {
            assertThat(recorder.traceToRoots(item(1))).isEmpty();
        }

        @Test
        @DisplayName("순환이 들어와도 무한루프 대신 즉시 실패한다")
        void guardsAgainstCycle() {
            // BomCycleValidator가 막지만, 직접 주입된 데이터를 방어한다
            recorder.record(item(20), item(10), bd("100"));
            recorder.record(item(10), item(20), bd("100"));

            assertThatThrownBy(() -> recorder.traceToRoots(item(10)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("depth");
        }
    }

    @Nested
    @DisplayName("노드 모델")
    class Nodes {

        @Test
        @DisplayName("DEMAND 노드에서 itemId를 꺼내려 하면 실패한다")
        void demandHasNoItemId() {
            assertThatThrownBy(() -> plan(1).itemId())
                    .isInstanceOf(IllegalStateException.class);
        }

        @Test
        @DisplayName("component는 ITEM 노드여야 한다")
        void componentMustBeItem() {
            assertThatThrownBy(() -> new PeggingLink(plan(1), plan(2), bd("10")))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("referenceId는 양수여야 한다")
        void rejectsNonPositiveId() {
            assertThatThrownBy(() -> PeggingNode.item(0, D))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("소요일이 없으면 NPE")
        void requiresDate() {
            assertThatThrownBy(() -> PeggingNode.item(1, null))
                    .isInstanceOf(NullPointerException.class);
        }
    }
}
