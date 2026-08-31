package com.madp.domain.production.domain.service;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 간격 채번 검증.
 *
 * <p>핵심은 <b>한 건을 옮길 때 한 행만 고치면 되는가</b>다. 그것이 안 되면 간격을 두는
 * 의미가 없고, 하루 480대 라인에서 한 건 이동에 479건 UPDATE가 난다.
 */
@DisplayName("SequenceNumbering — 간격 채번")
class SequenceNumberingTest {

    @Nested
    @DisplayName("초기 채번")
    class Initial {

        @Test
        @DisplayName("1000, 2000, 3000… 으로 매긴다")
        void assignsWithGaps() {
            assertThat(SequenceNumbering.initial(0)).isEqualTo(1000L);
            assertThat(SequenceNumbering.initial(1)).isEqualTo(2000L);
            assertThat(SequenceNumbering.initial(2)).isEqualTo(3000L);
        }

        @Test
        @DisplayName("★ 0이 아니라 1000에서 시작한다 — 맨 앞에 끼울 자리를 남긴다")
        void startsAtGapNotZero() {
            assertThat(SequenceNumbering.initial(0)).isPositive();
            assertThat(SequenceNumbering.between(0, SequenceNumbering.initial(0)))
                    .as("맨 앞으로 옮길 자리가 있어야 한다")
                    .isEqualTo(500L);
        }

        @Test
        @DisplayName("음수 인덱스는 거부한다")
        void rejectsNegativeIndex() {
            assertThatThrownBy(() -> SequenceNumbering.initial(-1))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("중간 삽입")
    class Between {

        @Test
        @DisplayName("★ 인접 두 항목의 중간값 하나만 있으면 된다")
        void takesTheMidpoint() {
            assertThat(SequenceNumbering.between(3000L, 4000L)).isEqualTo(3500L);
        }

        @Test
        @DisplayName("맨 뒤로 옮기면 마지막 + 간격")
        void appendsAtEnd() {
            assertThat(SequenceNumbering.between(5000L, null)).isEqualTo(6000L);
        }

        @Test
        @DisplayName("맨 앞으로 옮기면 첫 항목의 절반")
        void prependsAtFront() {
            assertThat(SequenceNumbering.between(0, 1000L)).isEqualTo(500L);
        }

        @Test
        @DisplayName("여러 번 끼워도 순서가 유지된다")
        void repeatedInsertionsKeepOrder() {
            long a = 1000L;
            long b = 2000L;

            long first = SequenceNumbering.between(a, b);          // 1500
            long second = SequenceNumbering.between(a, first);     // 1250
            long third = SequenceNumbering.between(a, second);     // 1125

            assertThat(third).isLessThan(second);
            assertThat(second).isLessThan(first);
            assertThat(first).isLessThan(b);
        }

        @Test
        @DisplayName("앞뒤가 뒤집히면 거부한다")
        void rejectsInvertedBounds() {
            assertThatThrownBy(() -> SequenceNumbering.between(4000L, 3000L))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> SequenceNumbering.between(3000L, 3000L))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("공간 소진")
    class Exhaustion {

        @Test
        @DisplayName("★ 붙어 있는 두 수 사이에는 만들지 않고 끊는다")
        void failsWhenNoIntegerFits() {
            assertThatThrownBy(() -> SequenceNumbering.between(1000L, 1001L))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).errorCode())
                    .isEqualTo(ErrorCode.ERR_PP_025);
        }

        @Test
        @DisplayName("같은 수를 만들어 순서를 무너뜨리지 않는다")
        void doesNotProduceDuplicates() {
            // 반올림으로 1000을 내놓으면 앞 항목과 순번이 겹쳐 순서가 사라진다
            assertThatThrownBy(() -> SequenceNumbering.between(1000L, 1001L))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("1000 간격이면 같은 자리에 약 10번 끼울 수 있다")
        void gapAllowsAboutTenInsertions() {
            assertThat(SequenceNumbering.remainingInsertions(1000L, 2000L))
                    .isEqualTo(9);
        }

        @Test
        @DisplayName("실제로 소진될 때까지 끼워 본다")
        void insertUntilExhausted() {
            long previous = 1000L;
            Long next = 2000L;
            int inserted = 0;

            while (true) {
                try {
                    next = SequenceNumbering.between(previous, next);
                    inserted++;
                } catch (BusinessException e) {
                    break;
                }
            }

            assertThat(inserted)
                    .as("1000 간격에서 같은 자리에 끼울 수 있는 횟수")
                    .isEqualTo(9);
        }

        @Test
        @DisplayName("맨 뒤 삽입은 소진되지 않는다")
        void appendNeverExhausts() {
            assertThat(SequenceNumbering.remainingInsertions(5000L, null))
                    .isEqualTo(Integer.MAX_VALUE);
        }
    }
}
