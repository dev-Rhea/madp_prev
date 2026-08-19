package com.madp.common.api.calendar;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 「날짜·수량 계산 규칙」 3장(가동일 vs 달력일)과 10장 검증 케이스를 테스트로 고정한다.
 *
 * <p>2026년 9월 기준. 9/5·6, 12·13, 19·20, 26·27이 주말이므로 평일만 가동일이면 22가동일이다.
 */
@DisplayName("WorkingDayCalculator — 가동일 계산")
class WorkingDayCalculatorTest {

    private static final LocalDate COVER_FROM = LocalDate.of(2026, 8, 1);
    private static final LocalDate COVER_TO = LocalDate.of(2026, 10, 31);

    /** 주말만 비가동. 추가 휴일은 인자로 넘긴다. */
    private static WorkingDayCalculator calculator(LocalDate... holidays) {
        return new WorkingDayCalculator(calendar(holidays));
    }

    private static BitSetWorkingCalendar calendar(LocalDate... holidays) {
        List<LocalDate> nonWorking = new ArrayList<>(Set.of(holidays));
        for (LocalDate d = COVER_FROM; !d.isAfter(COVER_TO); d = d.plusDays(1)) {
            if (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) {
                nonWorking.add(d);
            }
        }
        return BitSetWorkingCalendar.ofNonWorkingDays(COVER_FROM, COVER_TO, nonWorking);
    }

    private static LocalDate sep(int day) {
        return LocalDate.of(2026, 9, day);
    }

    @Nested
    @DisplayName("역산 — 착수일 포함, 소요일 제외")
    class MinusWorkingDays {

        @Test
        @DisplayName("리드타임 0이면 소요일 그대로")
        void zeroLeadTime() {
            assertThat(calculator().minusWorkingDays(sep(15), 0)).isEqualTo(sep(15));
        }

        @Test
        @DisplayName("규칙 문서 예시 — require 9/15, 3가동일 → 9/10")
        void documentedExample() {
            // 9/14(월) 소비 → 9/13·12 주말 건너뜀 → 9/11(금) 소비 → 9/10(목) 소비
            assertThat(calculator().minusWorkingDays(sep(15), 3)).isEqualTo(sep(10));
        }

        @Test
        @DisplayName("주말이 끼지 않으면 달력일과 같다 — require 9/17(목), 2가동일 → 9/15(화)")
        void withinSameWeek() {
            assertThat(calculator().minusWorkingDays(sep(17), 2)).isEqualTo(sep(15));
        }

        @Test
        @DisplayName("주말을 건너뛴다 — require 9/14(월), 1가동일 → 9/11(금)")
        void skipsWeekend() {
            assertThat(calculator().minusWorkingDays(sep(14), 1)).isEqualTo(sep(11));
        }

        @Test
        @DisplayName("연휴만큼 추가로 역산한다 — 9/24·25 휴일, require 9/28(월), 2가동일 → 9/22(화)")
        void skipsHoliday() {
            WorkingDayCalculator chuseok = calculator(sep(24), sep(25));

            // 9/27·26 주말 → 9/25·24 휴일 → 9/23(수) 소비 → 9/22(화) 소비
            assertThat(chuseok.minusWorkingDays(sep(28), 2)).isEqualTo(sep(22));
        }

        @Test
        @DisplayName("생산 리드타임(가동일)과 구매 리드타임(달력일)은 결과가 다르다")
        void workingDayDiffersFromCalendarDay() {
            LocalDate requireDate = sep(15);

            LocalDate production = calculator().minusWorkingDays(requireDate, 3);
            LocalDate purchase = requireDate.minusDays(3);   // PO는 캘린더를 보지 않는다

            assertThat(production).isEqualTo(sep(10));
            assertThat(purchase).isEqualTo(sep(12));
            assertThat(production)
                    .as("이 구분을 놓치면 구매 자재 발주일이 실제보다 이르게 나온다")
                    .isNotEqualTo(purchase);
        }

        @Test
        @DisplayName("긴 리드타임도 주말을 정확히 누적해 건너뛴다 — 30가동일")
        void longLeadTime() {
            LocalDate result = calculator().minusWorkingDays(sep(30), 30);

            // 역산 결과부터 소요일 직전까지 정확히 30가동일이어야 한다
            assertThat(calculator().countWorkingDays(result, sep(29))).isEqualTo(30);
        }

        @Test
        @DisplayName("음수 리드타임은 계약 위반")
        void rejectsNegative() {
            assertThatThrownBy(() -> calculator().minusWorkingDays(sep(15), -1))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("순산")
    class PlusWorkingDays {

        @Test
        @DisplayName("역산과 순산은 서로를 되돌린다")
        void roundTrip() {
            WorkingDayCalculator calc = calculator(sep(24), sep(25));

            for (int day : new int[]{1, 7, 15, 22, 28, 30}) {
                LocalDate origin = sep(day);
                if (!calc.isWorkingDay(origin)) {
                    continue;
                }
                LocalDate back = calc.minusWorkingDays(origin, 4);
                assertThat(calc.plusWorkingDays(back, 4))
                        .as("origin=%s", origin)
                        .isEqualTo(origin);
            }
        }

        @Test
        @DisplayName("주말을 건너뛰며 전진한다 — 9/11(금)에서 1가동일 → 9/14(월)")
        void skipsWeekendForward() {
            assertThat(calculator().plusWorkingDays(sep(11), 1)).isEqualTo(sep(14));
        }
    }

    @Nested
    @DisplayName("가동일 수 집계")
    class CountWorkingDays {

        @Test
        @DisplayName("2026년 9월은 22가동일")
        void countsMonth() {
            assertThat(calculator().countWorkingDays(sep(1), sep(30))).isEqualTo(22);
        }

        @Test
        @DisplayName("휴일 2일을 빼면 20가동일 — 월→일 분배의 분모가 되는 값")
        void countsMonthWithHolidays() {
            assertThat(calculator(sep(24), sep(25)).countWorkingDays(sep(1), sep(30)))
                    .isEqualTo(20);
        }

        @Test
        @DisplayName("양 끝을 포함한다")
        void inclusiveOnBothEnds() {
            assertThat(calculator().countWorkingDays(sep(14), sep(14))).isEqualTo(1);
            assertThat(calculator().countWorkingDays(sep(12), sep(12))).isZero();
        }

        @Test
        @DisplayName("from > to면 ERR_PP_006")
        void rejectsInvertedRange() {
            assertThatThrownBy(() -> calculator().countWorkingDays(sep(20), sep(10)))
                    .isInstanceOf(CalendarException.class)
                    .satisfies(e -> assertThat(((CalendarException) e).errorCode())
                            .isEqualTo("ERR_PP_006"));
        }
    }

    @Nested
    @DisplayName("월별 가동일 목록")
    class WorkingDaysOfMonth {

        @Test
        @DisplayName("날짜 오름차순으로 반환한다 — 잔여 수량을 앞쪽부터 배분해야 하므로 순서가 중요하다")
        void returnsSortedWorkingDays() {
            List<LocalDate> days = calculator().workingDaysOf(YearMonth.of(2026, 9));

            assertThat(days).hasSize(22);
            assertThat(days.get(0)).isEqualTo(sep(1));
            assertThat(days.get(days.size() - 1)).isEqualTo(sep(30));
            assertThat(days).isSorted();
            assertThat(days).doesNotContain(sep(5), sep(6), sep(12), sep(13));
        }

        @Test
        @DisplayName("휴일은 빠진다")
        void excludesHolidays() {
            List<LocalDate> days = calculator(sep(24), sep(25)).workingDaysOf(YearMonth.of(2026, 9));

            assertThat(days).hasSize(20).doesNotContain(sep(24), sep(25));
        }

        @Test
        @DisplayName("목록은 불변이다")
        void isImmutable() {
            List<LocalDate> days = calculator().workingDaysOf(YearMonth.of(2026, 9));

            assertThatThrownBy(() -> days.add(sep(5)))
                    .isInstanceOf(UnsupportedOperationException.class);
        }
    }

    @Nested
    @DisplayName("가동일 보정")
    class Snapping {

        @Test
        @DisplayName("비가동일이면 다음 가동일로 미룬다")
        void nextWorkingDay() {
            assertThat(calculator().nextWorkingDayOnOrAfter(sep(12))).isEqualTo(sep(14));
            assertThat(calculator().nextWorkingDayOnOrAfter(sep(14))).isEqualTo(sep(14));
        }

        @Test
        @DisplayName("비가동일이면 직전 가동일로 당긴다")
        void lastWorkingDay() {
            assertThat(calculator().lastWorkingDayOnOrBefore(sep(13))).isEqualTo(sep(11));
            assertThat(calculator().lastWorkingDayOnOrBefore(sep(11))).isEqualTo(sep(11));
        }

        @Test
        @DisplayName("연휴가 주말에 붙어 있어도 끝까지 건너뛴다")
        void skipsLongHoliday() {
            WorkingDayCalculator calc = calculator(sep(14), sep(15), sep(16));

            assertThat(calc.nextWorkingDayOnOrAfter(sep(12))).isEqualTo(sep(17));
        }
    }

    @Nested
    @DisplayName("미등록 구간 · 무한루프 방어")
    class Guards {

        @Test
        @DisplayName("적재 구간을 벗어나면 ERR_PP_006 — 기본값으로 넘겨짚지 않는다")
        void rejectsUncoveredDate() {
            BitSetWorkingCalendar narrow =
                    BitSetWorkingCalendar.ofNonWorkingDays(sep(1), sep(30), List.of());
            WorkingDayCalculator calc = new WorkingDayCalculator(narrow);

            assertThatThrownBy(() -> calc.minusWorkingDays(sep(2), 5))
                    .isInstanceOf(CalendarException.class)
                    .satisfies(e -> assertThat(((CalendarException) e).errorCode())
                            .isEqualTo("ERR_PP_006"));
        }

        @Test
        @DisplayName("조회 자체도 미등록이면 예외")
        void rejectsUncoveredLookup() {
            assertThatThrownBy(() -> calculator().isWorkingDay(LocalDate.of(2027, 1, 1)))
                    .isInstanceOf(CalendarException.class);
        }

        @Test
        @DisplayName("전 구간이 휴일이면 ERR_PP_007로 끊는다 — 무한루프 방지")
        void stopsWhenEverythingIsHoliday() {
            List<LocalDate> allDays = new ArrayList<>();
            for (LocalDate d = COVER_FROM; !d.isAfter(COVER_TO); d = d.plusDays(1)) {
                allDays.add(d);
            }
            BitSetWorkingCalendar allHoliday =
                    BitSetWorkingCalendar.ofNonWorkingDays(COVER_FROM, COVER_TO, allDays);
            WorkingDayCalculator calc = new WorkingDayCalculator(allHoliday, 10);

            assertThatThrownBy(() -> calc.minusWorkingDays(sep(15), 1))
                    .isInstanceOf(WorkingDayLookbackExceededException.class)
                    .satisfies(e -> {
                        WorkingDayLookbackExceededException ex =
                                (WorkingDayLookbackExceededException) e;
                        assertThat(ex.errorCode()).isEqualTo("ERR_PP_007");
                        assertThat(ex.maxScanDays()).isEqualTo(10);
                        assertThat(ex.origin()).isEqualTo(sep(15));
                    });
        }

        @Test
        @DisplayName("보정도 한계에 걸리면 끊는다")
        void snappingIsGuarded() {
            List<LocalDate> allDays = new ArrayList<>();
            for (LocalDate d = COVER_FROM; !d.isAfter(COVER_TO); d = d.plusDays(1)) {
                allDays.add(d);
            }
            WorkingDayCalculator calc = new WorkingDayCalculator(
                    BitSetWorkingCalendar.ofNonWorkingDays(COVER_FROM, COVER_TO, allDays), 5);

            assertThatThrownBy(() -> calc.nextWorkingDayOnOrAfter(sep(1)))
                    .isInstanceOf(WorkingDayLookbackExceededException.class);
        }

        @Test
        @DisplayName("maxScanDays는 1 미만일 수 없다")
        void rejectsInvalidMaxScanDays() {
            assertThatThrownBy(() -> new WorkingDayCalculator(calendar(), 0))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("calendar가 null이면 NPE")
        void rejectsNullCalendar() {
            assertThatThrownBy(() -> new WorkingDayCalculator(null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    @Nested
    @DisplayName("BitSetWorkingCalendar")
    class CalendarImpl {

        @Test
        @DisplayName("가동일 목록과 비가동일 목록 어느 쪽으로 만들어도 결과가 같다")
        void bothFactoriesAgree() {
            BitSetWorkingCalendar byNonWorking = BitSetWorkingCalendar.ofNonWorkingDays(
                    sep(1), sep(7), List.of(sep(5), sep(6)));
            BitSetWorkingCalendar byWorking = BitSetWorkingCalendar.ofWorkingDays(
                    sep(1), sep(7), List.of(sep(1), sep(2), sep(3), sep(4), sep(7)));

            for (int d = 1; d <= 7; d++) {
                assertThat(byWorking.isWorkingDay(sep(d)))
                        .as("day %d", d)
                        .isEqualTo(byNonWorking.isWorkingDay(sep(d)));
            }
        }

        @Test
        @DisplayName("적재 경계를 정확히 판정한다")
        void coverageBoundaries() {
            BitSetWorkingCalendar cal =
                    BitSetWorkingCalendar.ofNonWorkingDays(sep(10), sep(20), List.of());

            assertThat(cal.hasData(sep(9))).isFalse();
            assertThat(cal.hasData(sep(10))).isTrue();
            assertThat(cal.hasData(sep(20))).isTrue();
            assertThat(cal.hasData(sep(21))).isFalse();
            assertThat(cal.coverageFrom()).isEqualTo(sep(10));
            assertThat(cal.coverageTo()).isEqualTo(sep(20));
        }

        @Test
        @DisplayName("구간 밖의 날짜가 목록에 섞여 있어도 무시한다")
        void ignoresOutOfRangeInput() {
            BitSetWorkingCalendar cal = BitSetWorkingCalendar.ofNonWorkingDays(
                    sep(10), sep(12), List.of(sep(1), sep(11), sep(30)));

            assertThat(cal.totalWorkingDays()).isEqualTo(2);
            assertThat(cal.isWorkingDay(sep(11))).isFalse();
        }

        @Test
        @DisplayName("from > to면 ERR_PP_006")
        void rejectsInvertedRange() {
            assertThatThrownBy(() ->
                    BitSetWorkingCalendar.ofNonWorkingDays(sep(20), sep(10), List.of()))
                    .isInstanceOf(CalendarException.class);
        }

        @Test
        @DisplayName("3년치를 담아도 조회는 상수 시간이다")
        void handlesWideRange() {
            LocalDate from = LocalDate.of(2026, 1, 1);
            LocalDate to = LocalDate.of(2028, 12, 31);
            BitSetWorkingCalendar cal =
                    BitSetWorkingCalendar.ofNonWorkingDays(from, to, List.of(LocalDate.of(2027, 5, 5)));

            assertThat(cal.totalWorkingDays()).isEqualTo(1096 - 1);
            assertThat(cal.isWorkingDay(LocalDate.of(2027, 5, 5))).isFalse();
            assertThat(cal.isWorkingDay(LocalDate.of(2027, 5, 6))).isTrue();
        }
    }
}
