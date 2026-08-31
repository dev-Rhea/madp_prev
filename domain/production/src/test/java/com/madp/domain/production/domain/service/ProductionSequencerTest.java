package com.madp.domain.production.domain.service;

import com.madp.domain.production.domain.vo.SequenceCandidate;
import com.madp.domain.production.domain.vo.SequenceResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 생산순서 결정 검증.
 *
 * <p>확인하려는 것은 <b>두 목표의 절충이 실제로 성립하는가</b>다 — 셋업이 줄었는가,
 * 그리고 그 대가로 납기를 얼마나 양보했는가. 한쪽만 보면 알 수 없다.
 */
@DisplayName("ProductionSequencer — 생산순서 결정")
class ProductionSequencerTest {

    private static final LocalDate TARGET = LocalDate.of(2026, 9, 15);

    private static SequenceCandidate at(long id, LocalDate due, String setupGroup) {
        return new SequenceCandidate(id, 1000 + id, null, BigDecimal.TEN,
                due, setupGroup, null);
    }

    /** 납기가 같은 후보들. 셋업 그룹만 다르다. */
    private static List<SequenceCandidate> sameDay(String... groups) {
        List<SequenceCandidate> candidates = new ArrayList<>(groups.length);
        for (int i = 0; i < groups.length; i++) {
            candidates.add(at(i + 1, TARGET, groups[i]));
        }
        return candidates;
    }

    private static List<String> groupsOf(SequenceResult result) {
        return result.ordered().stream().map(SequenceCandidate::setupGroup).toList();
    }

    @Nested
    @DisplayName("셋업 그룹핑")
    class SetupGrouping {

        @Test
        @DisplayName("★ 번갈아 오는 순서를 묶어 전환을 줄인다")
        void groupsAlternatingSetups() {
            SequenceResult result = new ProductionSequencer(3)
                    .sequence(sameDay("RED", "BLUE", "RED", "BLUE", "RED"), TARGET);

            assertThat(result.baselineSetupChanges())
                    .as("EDD만 적용하면 RED BLUE RED BLUE RED — 매번 바뀐다")
                    .isEqualTo(4);
            assertThat(result.setupChanges()).isLessThan(result.baselineSetupChanges());
            assertThat(result.setupChangesAvoided()).isPositive();
        }

        @Test
        @DisplayName("창이 넓을수록 더 많이 묶인다 — 대신 납기를 더 양보한다")
        void widerLookaheadGroupsMore() {
            List<SequenceCandidate> candidates =
                    sameDay("RED", "BLUE", "BLUE", "BLUE", "RED");

            SequenceResult narrow = new ProductionSequencer(2).sequence(candidates, TARGET);
            SequenceResult wide = new ProductionSequencer(5).sequence(candidates, TARGET);

            assertThat(wide.setupChanges()).isLessThanOrEqualTo(narrow.setupChanges());
            assertThat(wide.pulledForward())
                    .as("더 묶으려면 더 당겨와야 한다")
                    .isGreaterThanOrEqualTo(narrow.pulledForward());
        }

        @Test
        @DisplayName("이미 묶여 있으면 순서를 건드리지 않는다")
        void alreadyGroupedStaysPut() {
            SequenceResult result = new ProductionSequencer(5)
                    .sequence(sameDay("RED", "RED", "BLUE", "BLUE"), TARGET);

            assertThat(groupsOf(result)).containsExactly("RED", "RED", "BLUE", "BLUE");
            assertThat(result.pulledForward()).isZero();
            assertThat(result.setupChangesAvoided()).isZero();
        }

        @Test
        @DisplayName("한 그룹뿐이면 전환이 없다")
        void singleGroupHasNoChanges() {
            SequenceResult result = new ProductionSequencer()
                    .sequence(sameDay("RED", "RED", "RED"), TARGET);

            assertThat(result.setupChanges()).isZero();
            assertThat(result.reductionPercent())
                    .as("줄일 것이 없었으므로 0이다 — 0으로 나누지 않는다")
                    .isZero();
        }

        @Test
        @DisplayName("★ 미지정 그룹은 서로 같다고 보지 않는다")
        void nullGroupsAreNotEqual() {
            SequenceResult result = new ProductionSequencer(5)
                    .sequence(sameDay(null, null, null), TARGET);

            assertThat(result.setupChanges())
                    .as("묶어봐야 실제로 같은 셋업이라는 보장이 없다")
                    .isZero();
            assertThat(result.pulledForward()).isZero();
        }
    }

    @Nested
    @DisplayName("EDD 우선순위")
    class EarliestDueDate {

        @Test
        @DisplayName("★ 지연분이 맨 앞에 온다")
        void backlogComesFirst() {
            List<SequenceCandidate> candidates = List.of(
                    at(1, TARGET, "RED"),
                    at(2, TARGET.minusDays(2), "BLUE"),      // 이틀 지연
                    at(3, TARGET.minusDays(1), "RED"));      // 하루 지연

            SequenceResult result = new ProductionSequencer(1).sequence(candidates, TARGET);

            assertThat(result.ordered())
                    .extracting(SequenceCandidate::dueDate)
                    .isSorted();
            assertThat(result.ordered().getFirst().productionPlanId()).isEqualTo(2);
        }

        @Test
        @DisplayName("★ 그룹핑이 창 밖의 납기를 앞지르지 못한다")
        void groupingCannotJumpTheWindow() {
            // 창이 1이면 앞보기가 없는 것과 같다 — 순수 EDD가 된다
            List<SequenceCandidate> candidates = List.of(
                    at(1, TARGET.minusDays(3), "RED"),
                    at(2, TARGET.minusDays(2), "BLUE"),
                    at(3, TARGET.minusDays(1), "BLUE"),
                    at(4, TARGET, "RED"));

            SequenceResult result = new ProductionSequencer(1).sequence(candidates, TARGET);

            assertThat(result.ordered())
                    .extracting(SequenceCandidate::productionPlanId)
                    .as("창이 없으면 납기 순서가 그대로 지켜진다")
                    .containsExactly(1L, 2L, 3L, 4L);
            assertThat(result.pulledForward()).isZero();
        }

        @Test
        @DisplayName("납기가 같으면 결정적으로 정렬된다 — Before/After 비교의 전제")
        void tiesAreDeterministic() {
            List<SequenceCandidate> candidates = List.of(
                    at(3, TARGET, null), at(1, TARGET, null), at(2, TARGET, null));

            SequenceResult first = new ProductionSequencer().sequence(candidates, TARGET);
            SequenceResult second = new ProductionSequencer().sequence(candidates, TARGET);

            assertThat(groupsOf(first)).isEqualTo(groupsOf(second));
            assertThat(first.ordered())
                    .extracting(SequenceCandidate::productionPlanId)
                    .containsExactly(1L, 2L, 3L);
        }

        @Test
        @DisplayName("지연분인지 판정할 수 있다")
        void backlogIsIdentifiable() {
            assertThat(at(1, TARGET.minusDays(1), null).isBacklog(TARGET)).isTrue();
            assertThat(at(2, TARGET, null).isBacklog(TARGET)).isFalse();
        }
    }

    @Nested
    @DisplayName("기준선")
    class Baseline {

        @Test
        @DisplayName("★ 그룹핑 없이 EDD만 했을 때의 전환 횟수를 함께 준다")
        void reportsBaseline() {
            SequenceResult result = new ProductionSequencer(5)
                    .sequence(sameDay("RED", "BLUE", "RED", "BLUE"), TARGET);

            assertThat(result.baselineSetupChanges())
                    .as("기준선이 없으면 줄였다는 주장에 근거가 없다")
                    .isEqualTo(3);
        }

        @Test
        @DisplayName("감소율을 낸다")
        void computesReduction() {
            SequenceResult result = new ProductionSequencer(5)
                    .sequence(sameDay("RED", "BLUE", "RED", "BLUE", "RED", "BLUE"), TARGET);

            assertThat(result.baselineSetupChanges()).isEqualTo(5);
            assertThat(result.reductionPercent()).isPositive();
            assertThat(result.setupChangesAvoided())
                    .isEqualTo(result.baselineSetupChanges() - result.setupChanges());
        }
    }

    @Nested
    @DisplayName("경계")
    class Edges {

        @Test
        @DisplayName("빈 목록이면 빈 결과")
        void emptyInput() {
            SequenceResult result = new ProductionSequencer().sequence(List.of(), TARGET);

            assertThat(result.size()).isZero();
            assertThat(result.setupChanges()).isZero();
        }

        @Test
        @DisplayName("한 건이면 전환이 없다")
        void singleCandidate() {
            SequenceResult result = new ProductionSequencer()
                    .sequence(sameDay("RED"), TARGET);

            assertThat(result.size()).isEqualTo(1);
            assertThat(result.setupChanges()).isZero();
        }

        @Test
        @DisplayName("모든 후보가 정확히 한 번씩 나온다 — 잃거나 겹치면 안 된다")
        void everyCandidateAppearsOnce() {
            List<SequenceCandidate> candidates =
                    sameDay("RED", "BLUE", "GREEN", "RED", "BLUE", "GREEN", "RED");

            SequenceResult result = new ProductionSequencer(4).sequence(candidates, TARGET);

            assertThat(result.ordered())
                    .hasSameSizeAs(candidates)
                    .containsExactlyInAnyOrderElementsOf(candidates);
        }

        @Test
        @DisplayName("창은 1 이상이어야 한다")
        void rejectsInvalidLookahead() {
            assertThatThrownBy(() -> new ProductionSequencer(0))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
