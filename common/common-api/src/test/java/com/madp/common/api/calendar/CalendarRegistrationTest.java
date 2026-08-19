package com.madp.common.api.calendar;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 미등록 구간 처리. <b>"비가동일"과 "등록되지 않은 날"은 다르다.</b>
 *
 * <p>둘을 구분하지 못하면 캘린더가 9월까지만 등록된 상태에서 10월을 계산할 때
 * 10월 전체를 휴일로 보고 발주일이 한없이 앞당겨진다. 그것도 <b>에러 없이</b>.
 */
@DisplayName("캘린더 등록 상태")
class CalendarRegistrationTest {

    private static LocalDate d(int day) {
        return LocalDate.of(2026, 9, day);
    }

    @Nested
    @DisplayName("ofRegistrations — DB 적재 경로")
    class Registrations {

        @Test
        @DisplayName("맵에 있는 날만 등록된 것으로 본다")
        void onlyMappedDaysAreRegistered() {
            Map<LocalDate, Boolean> registrations = new LinkedHashMap<>();
            registrations.put(d(1), true);
            registrations.put(d(2), false);

            BitSetWorkingCalendar calendar =
                    BitSetWorkingCalendar.ofRegistrations(d(1), d(5), registrations);

            assertThat(calendar.hasData(d(1))).isTrue();
            assertThat(calendar.hasData(d(2))).isTrue();
            assertThat(calendar.hasData(d(3)))
                    .as("구간 안이지만 등록되지 않았다")
                    .isFalse();
            assertThat(calendar.isWorkingDay(d(1))).isTrue();
            assertThat(calendar.isWorkingDay(d(2))).isFalse();
        }

        @Test
        @DisplayName("비가동일과 미등록일을 구분한다 — 한 비트로는 불가능한 구분")
        void distinguishesNonWorkingFromUnregistered() {
            Map<LocalDate, Boolean> registrations = Map.of(d(2), false);

            BitSetWorkingCalendar calendar =
                    BitSetWorkingCalendar.ofRegistrations(d(1), d(3), registrations);

            assertThat(calendar.hasData(d(2))).as("등록된 휴일").isTrue();
            assertThat(calendar.hasData(d(1))).as("미등록").isFalse();
            assertThat(calendar.isWorkingDay(d(2))).isFalse();
            assertThatThrownBy(() -> calendar.isWorkingDay(d(1)))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("빠진 날이 있는지 알려준다 — 적재 직후 검증용")
        void reportsGaps() {
            BitSetWorkingCalendar complete = BitSetWorkingCalendar.ofRegistrations(
                    d(1), d(3), Map.of(d(1), true, d(2), true, d(3), false));
            BitSetWorkingCalendar partial = BitSetWorkingCalendar.ofRegistrations(
                    d(1), d(3), Map.of(d(1), true));

            assertThat(complete.hasGaps()).isFalse();
            assertThat(complete.registeredDayCount()).isEqualTo(3);
            assertThat(partial.hasGaps()).isTrue();
            assertThat(partial.registeredDayCount()).isEqualTo(1);
        }

        @Test
        @DisplayName("구간 밖의 등록은 무시한다")
        void ignoresOutOfRange() {
            BitSetWorkingCalendar calendar = BitSetWorkingCalendar.ofRegistrations(
                    d(10), d(12), Map.of(d(1), true, d(11), true, d(30), true));

            assertThat(calendar.registeredDayCount()).isEqualTo(1);
            assertThat(calendar.hasData(d(11))).isTrue();
        }

        @Test
        @DisplayName("빈 등록이면 구간 전체가 미등록")
        void emptyRegistrations() {
            BitSetWorkingCalendar calendar =
                    BitSetWorkingCalendar.ofRegistrations(d(1), d(5), Map.of());

            assertThat(calendar.hasGaps()).isTrue();
            assertThat(calendar.registeredDayCount()).isZero();
            assertThat(calendar.hasData(d(3))).isFalse();
        }
    }

    @Nested
    @DisplayName("기존 팩토리는 구간 전체를 등록으로 본다")
    class LegacyFactories {

        @Test
        @DisplayName("ofNonWorkingDays — 목록에 없는 날은 미등록이 아니라 가동일")
        void nonWorkingDaysFactory() {
            BitSetWorkingCalendar calendar =
                    BitSetWorkingCalendar.ofNonWorkingDays(d(1), d(5), List.of(d(3)));

            assertThat(calendar.hasGaps()).isFalse();
            assertThat(calendar.hasData(d(2))).isTrue();
            assertThat(calendar.isWorkingDay(d(2))).isTrue();
            assertThat(calendar.isWorkingDay(d(3))).isFalse();
        }

        @Test
        @DisplayName("ofWorkingDays — 목록에 없는 날은 미등록이 아니라 휴일")
        void workingDaysFactory() {
            BitSetWorkingCalendar calendar =
                    BitSetWorkingCalendar.ofWorkingDays(d(1), d(5), List.of(d(1), d(2)));

            assertThat(calendar.hasGaps()).isFalse();
            assertThat(calendar.hasData(d(4))).isTrue();
            assertThat(calendar.isWorkingDay(d(4))).isFalse();
        }
    }

    @Nested
    @DisplayName("계산기와의 연동")
    class WithCalculator {

        @Test
        @DisplayName("미등록일을 만나면 ERR_PP_006 — 조용히 넘어가지 않는다")
        void calculatorStopsAtGap() {
            // 9/3만 비어 있다
            Map<LocalDate, Boolean> registrations = new LinkedHashMap<>();
            for (int day = 1; day <= 10; day++) {
                if (day != 3) {
                    registrations.put(d(day), true);
                }
            }
            WorkingDayCalculator calculator = new WorkingDayCalculator(
                    BitSetWorkingCalendar.ofRegistrations(d(1), d(10), registrations));

            assertThat(calculator.minusWorkingDays(d(6), 2))
                    .as("구멍을 지나지 않으면 정상 계산된다")
                    .isEqualTo(d(4));

            assertThatThrownBy(() -> calculator.minusWorkingDays(d(6), 4))
                    .as("9/3을 지나야 하므로 끊긴다")
                    .isInstanceOf(CalendarException.class)
                    .satisfies(e -> assertThat(((CalendarException) e).errorCode())
                            .isEqualTo("ERR_PP_006"));
        }

        @Test
        @DisplayName("전 구간 등록되어 있으면 평소처럼 동작한다")
        void fullyRegistered() {
            Map<LocalDate, Boolean> registrations = new LinkedHashMap<>();
            for (int day = 1; day <= 10; day++) {
                registrations.put(d(day), day % 7 != 0);
            }
            WorkingDayCalculator calculator = new WorkingDayCalculator(
                    BitSetWorkingCalendar.ofRegistrations(d(1), d(10), registrations));

            assertThat(calculator.countWorkingDays(d(1), d(10))).isEqualTo(9);
        }
    }
}
