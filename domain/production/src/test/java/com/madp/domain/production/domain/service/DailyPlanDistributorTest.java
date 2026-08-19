package com.madp.domain.production.domain.service;

import com.madp.common.api.calendar.BitSetWorkingCalendar;
import com.madp.common.api.calendar.WorkingDayCalculator;
import com.madp.domain.production.domain.vo.CapacityMode;
import com.madp.domain.production.domain.vo.DailyPlanAllocation;
import com.madp.domain.production.domain.vo.PlanDistribution;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 「날짜·수량 계산 규칙」 8장 Time Bucket 전환을 고정한다.
 */
@DisplayName("DailyPlanDistributor — 월 계획 일 단위 분배")
class DailyPlanDistributorTest {

    private final DailyPlanDistributor distributor = new DailyPlanDistributor();

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    /** 연속한 가동일 n개. */
    private static List<LocalDate> days(int count) {
        List<LocalDate> days = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            days.add(LocalDate.of(2026, 9, 1).plusDays(i));
        }
        return days;
    }

    @Nested
    @DisplayName("규칙 문서 예시")
    class DocumentedExample {

        @Test
        @DisplayName("10,000대 / 21가동일 → 앞 4일 477, 나머지 476")
        void frontLoadedRemainder() {
            PlanDistribution result = distributor.distribute(bd("10000"), days(21));

            assertThat(result.dayCount()).isEqualTo(21);
            for (int i = 0; i < 4; i++) {
                assertThat(result.allocations().get(i).quantity())
                        .as("앞쪽 %d번째", i)
                        .isEqualByComparingTo("477");
            }
            for (int i = 4; i < 21; i++) {
                assertThat(result.allocations().get(i).quantity())
                        .as("%d번째", i)
                        .isEqualByComparingTo("476");
            }
        }

        @Test
        @DisplayName("총합이 목표 수량과 정확히 일치한다")
        void conservesTotal() {
            assertThat(distributor.distribute(bd("10000"), days(21)).totalQuantity())
                    .isEqualByComparingTo("10000");
        }

        @Test
        @DisplayName("잔여는 앞쪽에 몰린다 — 뒤에 쌓으면 월말 납기 리스크가 커진다")
        void remainderGoesToFront() {
            PlanDistribution result = distributor.distribute(bd("10000"), days(21));

            BigDecimal first = result.allocations().get(0).quantity();
            BigDecimal last = result.allocations().get(20).quantity();

            assertThat(first).isGreaterThan(last);
        }
    }

    @Nested
    @DisplayName("총합 보존 — 분배에서 가장 흔한 사고")
    class Conservation {

        @Test
        @DisplayName("나눠떨어지는 경우")
        void divisible() {
            PlanDistribution result = distributor.distribute(bd("1000"), days(10));

            assertThat(result.totalQuantity()).isEqualByComparingTo("1000");
            assertThat(result.allocations())
                    .extracting(DailyPlanAllocation::quantity)
                    .allSatisfy(q -> assertThat(q).isEqualByComparingTo("100"));
        }

        @Test
        @DisplayName("가동일이 목표보다 많은 경우 — 뒤쪽은 0이 된다")
        void moreDaysThanQuantity() {
            PlanDistribution result = distributor.distribute(bd("3"), days(10));

            assertThat(result.totalQuantity()).isEqualByComparingTo("3");
            assertThat(result.allocations().get(0).quantity()).isEqualByComparingTo("1");
            assertThat(result.allocations().get(2).quantity()).isEqualByComparingTo("1");
            assertThat(result.allocations().get(3).quantity()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("가동일 1일이면 전량 그날에")
        void singleDay() {
            PlanDistribution result = distributor.distribute(bd("777"), days(1));

            assertThat(result.allocations().get(0).quantity()).isEqualByComparingTo("777");
        }

        @Test
        @DisplayName("소수 목표 수량도 합계가 보존된다 — 소수 잔여는 첫날에")
        void fractionalTarget() {
            PlanDistribution result = distributor.distribute(bd("100.5"), days(4));

            assertThat(result.totalQuantity()).isEqualByComparingTo("100.5");
            assertThat(result.allocations().get(0).quantity()).isEqualByComparingTo("25.5");
            assertThat(result.allocations().get(1).quantity()).isEqualByComparingTo("25");
            assertThat(result.allocations().get(3).quantity()).isEqualByComparingTo("25");
        }

        @Test
        @DisplayName("정수 잔여와 소수 잔여가 함께 있어도 보존된다")
        void integerAndFractionalRemainder() {
            // 103.7 / 4 → base 25, 잔여 3.7 → 앞 3일 +1, 첫날에 0.7 추가
            PlanDistribution result = distributor.distribute(bd("103.7"), days(4));

            assertThat(result.totalQuantity()).isEqualByComparingTo("103.7");
            assertThat(result.allocations().get(0).quantity()).isEqualByComparingTo("26.7");
            assertThat(result.allocations().get(1).quantity()).isEqualByComparingTo("26");
            assertThat(result.allocations().get(2).quantity()).isEqualByComparingTo("26");
            assertThat(result.allocations().get(3).quantity()).isEqualByComparingTo("25");
        }

        @Test
        @DisplayName("여러 조합에서 총합이 항상 보존된다")
        void conservesAcrossManyCombinations() {
            for (int qty = 1; qty <= 200; qty += 7) {
                for (int dayCount = 1; dayCount <= 31; dayCount += 3) {
                    BigDecimal target = BigDecimal.valueOf(qty);
                    assertThat(distributor.distribute(target, days(dayCount)).totalQuantity())
                            .as("qty=%d days=%d", qty, dayCount)
                            .isEqualByComparingTo(target);
                }
            }
        }
    }

    @Nested
    @DisplayName("캘린더 연동")
    class WithCalendar {

        @Test
        @DisplayName("2026년 9월(22가동일)에 배분하면 주말은 빠진다")
        void usesWorkingDaysOnly() {
            List<LocalDate> nonWorking = new ArrayList<>();
            LocalDate from = LocalDate.of(2026, 9, 1);
            LocalDate to = LocalDate.of(2026, 9, 30);
            for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
                if (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) {
                    nonWorking.add(d);
                }
            }
            WorkingDayCalculator calculator = new WorkingDayCalculator(
                    BitSetWorkingCalendar.ofNonWorkingDays(from, to, nonWorking));

            PlanDistribution result = distributor.distribute(
                    bd("10000"), YearMonth.of(2026, 9), calculator);

            assertThat(result.dayCount()).isEqualTo(22);
            assertThat(result.totalQuantity()).isEqualByComparingTo("10000");
            assertThat(result.quantityOn(LocalDate.of(2026, 9, 5)))
                    .as("토요일에는 배분되지 않는다")
                    .isEqualByComparingTo("0");
            assertThat(result.quantityOn(LocalDate.of(2026, 9, 1))).isGreaterThan(BigDecimal.ZERO);
        }
    }

    @Nested
    @DisplayName("라인 CAPA")
    class Capacity {

        @Test
        @DisplayName("INFINITE — 초과해도 등록을 허용하고 경고만 남긴다")
        void infiniteModeWarns() {
            PlanDistribution result = distributor.distribute(
                    bd("6200"), days(10), bd("500"), CapacityMode.INFINITE);

            assertThat(result.hasWarnings()).isTrue();
            assertThat(result.warnings()).hasSize(10);
            assertThat(result.warnings().get(0).errorCode()).isEqualTo("ERR_PP_014");
            assertThat(result.warnings().get(0).capacity()).isEqualByComparingTo("500");
            assertThat(result.warnings().get(0).planned()).isEqualByComparingTo("620");
            assertThat(result.warnings().get(0).excess()).isEqualByComparingTo("120");
        }

        @Test
        @DisplayName("초과한 날만 경고가 붙는다")
        void warnsOnlyOnExceededDays() {
            // 1004 / 10 → 앞 4일 101, 나머지 100. capacity 100이면 앞 4일만 초과
            PlanDistribution result = distributor.distribute(
                    bd("1004"), days(10), bd("100"), CapacityMode.INFINITE);

            assertThat(result.warnings()).hasSize(4);
        }

        @Test
        @DisplayName("CAPA 이내면 경고가 없다")
        void withinCapacity() {
            PlanDistribution result = distributor.distribute(
                    bd("1000"), days(10), bd("500"), CapacityMode.INFINITE);

            assertThat(result.hasWarnings()).isFalse();
        }

        @Test
        @DisplayName("FINITE — 초과하면 ERR_PP_014로 거부한다")
        void finiteModeRejects() {
            assertThatThrownBy(() -> distributor.distribute(
                    bd("6200"), days(10), bd("500"), CapacityMode.FINITE))
                    .isInstanceOf(PlanDistributionException.class)
                    .satisfies(e -> assertThat(((PlanDistributionException) e).errorCode())
                            .isEqualTo("ERR_PP_014"));
        }

        @Test
        @DisplayName("capacity를 넘기지 않으면 검증하지 않는다")
        void noCapacityCheck() {
            PlanDistribution result = distributor.distribute(
                    bd("999999"), days(2), null, CapacityMode.FINITE);

            assertThat(result.hasWarnings()).isFalse();
        }
    }

    @Nested
    @DisplayName("경계")
    class Guards {

        @Test
        @DisplayName("가동일이 없으면 ERR_PP_015")
        void noWorkingDay() {
            assertThatThrownBy(() -> distributor.distribute(bd("1000"), List.of()))
                    .isInstanceOf(PlanDistributionException.class)
                    .satisfies(e -> assertThat(((PlanDistributionException) e).errorCode())
                            .isEqualTo("ERR_PP_015"));
        }

        @Test
        @DisplayName("목표 수량이 0 이하면 계약 위반")
        void rejectsNonPositiveTarget() {
            assertThatThrownBy(() -> distributor.distribute(BigDecimal.ZERO, days(5)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> distributor.distribute(bd("-1"), days(5)))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("결과 목록은 불변이다")
        void resultIsImmutable() {
            PlanDistribution result = distributor.distribute(bd("100"), days(5));

            assertThatThrownBy(() -> result.allocations().clear())
                    .isInstanceOf(UnsupportedOperationException.class);
        }

        @Test
        @DisplayName("배분되지 않은 날짜를 조회하면 0")
        void unknownDateIsZero() {
            PlanDistribution result = distributor.distribute(bd("100"), days(5));

            assertThat(result.quantityOn(LocalDate.of(2027, 1, 1))).isEqualByComparingTo("0");
        }
    }
}
