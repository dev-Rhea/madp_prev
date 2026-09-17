package com.madp.domain.scm.domain.service;

import com.madp.common.api.calendar.BitSetWorkingCalendar;
import com.madp.common.api.calendar.CalendarException;
import com.madp.common.api.calendar.WorkingDayCalculator;
import com.madp.domain.scm.domain.vo.MrpExceptionCode;
import com.madp.domain.scm.domain.vo.MrpSeverity;
import com.madp.domain.scm.domain.vo.OrderType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 「날짜·수량 계산 규칙」 10장 LeadTimeOffsetterTest 표를 고정한다.
 *
 * <p>2026년 9월. 주말만 비가동이며, 추석 케이스는 9/24·25를 휴일로 추가한다.
 */
@DisplayName("LeadTimeOffsetter — 발주 착수일 역산")
class LeadTimeOffsetterTest {

    private static final LocalDate COVER_FROM = LocalDate.of(2026, 8, 1);
    private static final LocalDate COVER_TO = LocalDate.of(2026, 10, 31);
    private static final LocalDate TODAY = LocalDate.of(2026, 9, 1);

    private static LeadTimeOffsetter offsetter(LocalDate... holidays) {
        List<LocalDate> nonWorking = new ArrayList<>(Set.of(holidays));
        for (LocalDate d = COVER_FROM; !d.isAfter(COVER_TO); d = d.plusDays(1)) {
            if (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) {
                nonWorking.add(d);
            }
        }
        return new LeadTimeOffsetter(new WorkingDayCalculator(
                BitSetWorkingCalendar.ofNonWorkingDays(COVER_FROM, COVER_TO, nonWorking)));
    }

    private static LocalDate sep(int day) {
        return LocalDate.of(2026, 9, day);
    }

    @Nested
    @DisplayName("규칙 문서 기대값 표")
    class DocumentedCases {

        @Test
        @DisplayName("리드타임 0 — require 9/15 → 9/15 (당일 조달)")
        void zeroLeadTime() {
            LeadTimeOffsetResult result = offsetter()
                    .offsetBackward(sep(15), 0, OrderType.WO, TODAY);

            assertThat(result.orderReleaseDate()).isEqualTo(sep(15));
            assertThat(result.exceptions()).isEmpty();
        }

        @Test
        @DisplayName("주말 없음 — require 9/17(목), lt 2, WO → 9/15(화)")
        void withinSameWeek() {
            assertThat(offsetter().offsetBackward(sep(17), 2, OrderType.WO, TODAY)
                    .orderReleaseDate()).isEqualTo(sep(15));
        }

        @Test
        @DisplayName("주말 건너뜀 — require 9/14(월), lt 1, WO → 9/11(금)")
        void skipsWeekend() {
            assertThat(offsetter().offsetBackward(sep(14), 1, OrderType.WO, TODAY)
                    .orderReleaseDate()).isEqualTo(sep(11));
        }

        @Test
        @DisplayName("연휴 건너뜀 — 9/24·25 휴일, require 9/28(월), lt 2, WO → 9/22(화)")
        void skipsHoliday() {
            assertThat(offsetter(sep(24), sep(25))
                    .offsetBackward(sep(28), 2, OrderType.WO, TODAY)
                    .orderReleaseDate()).isEqualTo(sep(22));
        }

        @Test
        @DisplayName("구매는 달력일 — require 9/15, lt 3, PO → 9/12 (주말 무관)")
        void purchaseUsesCalendarDays() {
            assertThat(offsetter().offsetBackward(sep(15), 3, OrderType.PO, TODAY)
                    .orderReleaseDate()).isEqualTo(sep(12));
        }

        @Test
        @DisplayName("캘린더 미등록 — 범위 밖이면 ERR_PP_006")
        void calendarNotRegistered() {
            LeadTimeOffsetter narrow = new LeadTimeOffsetter(new WorkingDayCalculator(
                    BitSetWorkingCalendar.ofNonWorkingDays(sep(1), sep(30), List.of())));

            assertThatThrownBy(() -> narrow.offsetBackward(sep(2), 5, OrderType.WO, TODAY))
                    .isInstanceOf(CalendarException.class)
                    .satisfies(e -> assertThat(((CalendarException) e).errorCode())
                            .isEqualTo("ERR_PP_006"));
        }
    }

    @Nested
    @DisplayName("WO와 PO는 결과가 다르다")
    class DayBasis {

        @Test
        @DisplayName("같은 리드타임이어도 주말이 끼면 갈린다")
        void divergeAcrossWeekend() {
            LocalDate wo = offsetter().offsetBackward(sep(15), 3, OrderType.WO, TODAY)
                    .orderReleaseDate();
            LocalDate po = offsetter().offsetBackward(sep(15), 3, OrderType.PO, TODAY)
                    .orderReleaseDate();

            assertThat(wo).isEqualTo(sep(10));
            assertThat(po).isEqualTo(sep(12));
            assertThat(wo).isBefore(po);
        }

        @Test
        @DisplayName("PO는 캘린더를 전혀 보지 않으므로 휴일 설정에 영향받지 않는다")
        void purchaseIgnoresHolidays() {
            LocalDate withHolidays = offsetter(sep(10), sep(11), sep(12))
                    .offsetBackward(sep(15), 3, OrderType.PO, TODAY).orderReleaseDate();

            assertThat(withHolidays).isEqualTo(sep(12));
        }

        @Test
        @DisplayName("OrderType이 기준 달력을 들고 있다")
        void dayBasisIsOnEnum() {
            assertThat(OrderType.WO.dayBasis()).isEqualTo(OrderType.DayBasis.WORKING_DAY);
            assertThat(OrderType.PO.dayBasis()).isEqualTo(OrderType.DayBasis.CALENDAR_DAY);
        }
    }

    @Nested
    @DisplayName("발주일이 과거인 경우 — ERR_SC_901")
    class PastDue {

        @Test
        @DisplayName("과거로 나와도 오늘로 당기지 않고 WARN만 붙인다")
        void doesNotClampToToday() {
            LocalDate today = sep(20);

            LeadTimeOffsetResult result = offsetter()
                    .offsetBackward(sep(15), 3, OrderType.WO, today);

            assertThat(result.orderReleaseDate())
                    .as("임의 보정하면 실현 불가능한 계획이 가능한 것처럼 보인다")
                    .isEqualTo(sep(10));
            assertThat(result.isPastDue()).isTrue();
            assertThat(result.exceptions()).containsExactly(MrpExceptionCode.ERR_SC_901);
        }

        @Test
        @DisplayName("ERR_SC_901은 WARN이므로 배치를 실패시키지 않는다")
        void pastDueIsWarnOnly() {
            LeadTimeOffsetResult result = offsetter()
                    .offsetBackward(sep(15), 3, OrderType.WO, sep(20));

            assertThat(result.hasError()).isFalse();
            assertThat(result.isSkipped()).isFalse();
            assertThat(MrpExceptionCode.ERR_SC_901.severity()).isEqualTo(MrpSeverity.WARN);
        }

        @Test
        @DisplayName("발주일이 오늘이면 아직 늦은 것이 아니다")
        void todayIsNotPastDue() {
            LeadTimeOffsetResult result = offsetter()
                    .offsetBackward(sep(15), 3, OrderType.WO, sep(10));

            assertThat(result.isPastDue()).isFalse();
            assertThat(result.exceptions()).isEmpty();
        }

        @Test
        @DisplayName("리드타임이 길수록 과거로 밀린다")
        void longLeadTimeBecomesPastDue() {
            LocalDate today = sep(15);

            assertThat(offsetter().offsetBackward(sep(30), 5, OrderType.WO, today).isPastDue())
                    .isFalse();
            assertThat(offsetter().offsetBackward(sep(30), 30, OrderType.WO, today).isPastDue())
                    .isTrue();
        }
    }

    @Nested
    @DisplayName("리드타임 미설정 — ERR_SC_904")
    class MissingLeadTime {

        @Test
        @DisplayName("null이면 예외를 던지지 않고 skip 결과를 돌려준다")
        void nullLeadTimeSkips() {
            LeadTimeOffsetResult result = offsetter()
                    .offsetBackward(sep(15), null, OrderType.WO, TODAY);

            assertThat(result.isSkipped()).isTrue();
            assertThat(result.orderReleaseDate()).isNull();
            assertThat(result.exceptions()).containsExactly(MrpExceptionCode.ERR_SC_904);
        }

        @Test
        @DisplayName("ERR_SC_904는 ERROR이므로 배치가 COMPLETED_WITH_ERROR가 된다")
        void missingLeadTimeIsError() {
            LeadTimeOffsetResult result = offsetter()
                    .offsetBackward(sep(15), null, OrderType.WO, TODAY);

            assertThat(result.hasError()).isTrue();
            assertThat(MrpExceptionCode.ERR_SC_904.severity()).isEqualTo(MrpSeverity.ERROR);
        }

        @Test
        @DisplayName("음수 리드타임도 기준정보 오류로 보고 skip한다")
        void negativeLeadTimeSkips() {
            LeadTimeOffsetResult result = offsetter()
                    .offsetBackward(sep(15), -1, OrderType.WO, TODAY);

            assertThat(result.isSkipped()).isTrue();
            assertThat(result.exceptions()).containsExactly(MrpExceptionCode.ERR_SC_904);
        }

        @Test
        @DisplayName("skip된 결과에서 날짜를 꺼내려 하면 즉시 실패한다")
        void requireDateOnSkipped() {
            LeadTimeOffsetResult result = offsetter()
                    .offsetBackward(sep(15), null, OrderType.WO, TODAY);

            assertThatThrownBy(result::requireOrderReleaseDate)
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Nested
    @DisplayName("결과 객체")
    class Result {

        @Test
        @DisplayName("예외 목록은 불변이다")
        void exceptionsAreImmutable() {
            LeadTimeOffsetResult result = offsetter()
                    .offsetBackward(sep(15), 3, OrderType.WO, TODAY);

            assertThatThrownBy(() -> result.exceptions().add(MrpExceptionCode.ERR_SC_902))
                    .isInstanceOf(UnsupportedOperationException.class);
        }

        @Test
        @DisplayName("900번대 코드의 등급이 문서와 일치한다")
        void severitiesMatchDocument() {
            assertThat(MrpExceptionCode.ERR_SC_901.isError()).isFalse();
            assertThat(MrpExceptionCode.ERR_SC_902.isError()).isFalse();
            assertThat(MrpExceptionCode.ERR_SC_903.isError()).isFalse();
            assertThat(MrpExceptionCode.ERR_SC_904.isError()).isTrue();
            assertThat(MrpExceptionCode.ERR_SC_905.isError()).isTrue();
            assertThat(MrpExceptionCode.ERR_SC_906.isError()).isTrue();
            assertThat(MrpExceptionCode.ERR_SC_907.isError()).isFalse();
        }

        @Test
        @DisplayName("필수 인자가 null이면 NPE")
        void rejectsNullArguments() {
            LeadTimeOffsetter offsetter = offsetter();

            assertThatThrownBy(() -> offsetter.offsetBackward(null, 1, OrderType.WO, TODAY))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> offsetter.offsetBackward(sep(15), 1, null, TODAY))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> offsetter.offsetBackward(sep(15), 1, OrderType.WO, null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    @Nested
    @DisplayName("캘린더 적재 구간")
    class Lookback {

        @Test
        @DisplayName("레벨마다 리드타임을 한 번씩 거슬러 오르고, 가동일이라 두 배로 잡는다")
        void coversEveryLevel() {
            assertThat(LeadTimeOffsetter.requiredLookbackDays(4, 59)).isEqualTo(590);
            assertThat(LeadTimeOffsetter.requiredLookbackDays(0, 10)).isEqualTo(20);
            assertThat(LeadTimeOffsetter.requiredLookbackDays(3, 0)).isZero();
        }

        @Test
        @DisplayName("★ 가장 깊은 경로의 역산도 그 구간 안에서 끝난다 — 고정 180일로는 벗어난다")
        void deepestChainStaysInsideTheWindow() {
            int maxLevel = 4;
            int leadTime = 59;
            LocalDate require = LocalDate.of(2026, 9, 1);
            LocalDate from = require.minusDays(LeadTimeOffsetter.requiredLookbackDays(maxLevel, leadTime));

            List<LocalDate> weekends = new ArrayList<>();
            for (LocalDate d = from; !d.isAfter(require); d = d.plusDays(1)) {
                if (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) {
                    weekends.add(d);
                }
            }
            LeadTimeOffsetter offsetter = new LeadTimeOffsetter(new WorkingDayCalculator(
                    BitSetWorkingCalendar.ofNonWorkingDays(from, require, weekends)));

            LocalDate date = require;
            for (int level = 0; level <= maxLevel; level++) {
                date = offsetter.offsetBackward(date, leadTime, OrderType.WO, TODAY).orderReleaseDate();
            }

            assertThat(date).isAfterOrEqualTo(from);
            assertThat(date).as("고정 180일 구간이었다면 여기서 벗어났다")
                    .isBefore(require.minusDays(180));
        }
    }

}
