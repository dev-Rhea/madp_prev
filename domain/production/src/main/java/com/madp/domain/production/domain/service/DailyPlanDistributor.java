package com.madp.domain.production.domain.service;

import com.madp.common.api.calendar.WorkingDayCalculator;
import com.madp.domain.production.domain.vo.CapacityMode;
import com.madp.domain.production.domain.vo.CapacityWarning;
import com.madp.domain.production.domain.vo.DailyPlanAllocation;
import com.madp.domain.production.domain.vo.PlanDistribution;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 월 단위 계획을 일 단위로 쪼갠다 — 「날짜·수량 계산 규칙」 8장 Time Bucket 전환.
 *
 * <pre>
 *   월 목표 10,000대, 해당 월 가동일 21일
 *   일별 = floor(10000 / 21) = 476  (×21 = 9,996)
 *   잔여 = 4  →  앞쪽 4개 가동일에 1대씩 추가
 * </pre>
 *
 * <p><b>잔여는 앞쪽에 배분한다</b>({@code remainder-strategy: FRONT_LOADED}).
 * 뒤에 몰면 월말에 물량이 쌓여 납기 리스크가 커진다.
 *
 * <p><b>총합은 목표 수량과 정확히 일치한다.</b> 분배에서 가장 흔한 사고가 나머지를 흘려
 * 총합이 어긋나는 것이다. 그래서 여기서는 반올림 정책을 아예 쓰지 않는다 — 몫을 정수부로
 * 끊고 나머지를 <em>정확히</em> 재분배하므로 구조적으로 손실이 생길 수 없다.
 * 목표 수량이 소수라도(예: 100.5) 소수 잔여가 첫 가동일에 얹혀 합계가 보존된다.
 *
 * <p><b>비가동일에는 배분하지 않는다.</b> 가동일 목록만 받는다.
 */
public final class DailyPlanDistributor {

    /**
     * 가동일 목록에 직접 배분한다.
     *
     * @param targetQty   월 목표 수량. 0 이하는 계약 위반
     * @param workingDays 가동일. 날짜 오름차순이어야 하며 비어 있으면 ERR_PP_015
     */
    public PlanDistribution distribute(BigDecimal targetQty, List<LocalDate> workingDays) {
        return distribute(targetQty, workingDays, null, CapacityMode.INFINITE);
    }

    /**
     * 캘린더에서 해당 월의 가동일을 뽑아 배분한다.
     *
     * @throws com.madp.common.api.calendar.CalendarException 캘린더 미등록 구간 (ERR_PP_006)
     */
    public PlanDistribution distribute(
            BigDecimal targetQty, YearMonth yearMonth, WorkingDayCalculator calculator) {

        Objects.requireNonNull(calculator, "calculator must not be null");
        return distribute(targetQty, calculator.workingDaysOf(yearMonth), null, CapacityMode.INFINITE);
    }

    /**
     * 라인 생산능력까지 검증하며 배분한다.
     *
     * @param dailyCapacity 라인 일일 생산능력. null이면 검증하지 않는다
     * @param mode          INFINITE면 경고만, FINITE면 ERR_PP_014로 거부
     */
    public PlanDistribution distribute(
            BigDecimal targetQty,
            List<LocalDate> workingDays,
            BigDecimal dailyCapacity,
            CapacityMode mode) {

        Objects.requireNonNull(targetQty, "targetQty must not be null");
        Objects.requireNonNull(workingDays, "workingDays must not be null");
        Objects.requireNonNull(mode, "mode must not be null");
        if (targetQty.signum() <= 0) {
            // 수량 검증은 API 계층(ERR_DM_007 / Bean Validation)에서 이미 걸러진다.
            // 여기까지 왔다면 호출 측 버그다.
            throw new IllegalArgumentException("targetQty must be positive: " + targetQty);
        }
        if (workingDays.isEmpty()) {
            throw PlanDistributionException.noWorkingDay();
        }

        List<BigDecimal> quantities = split(targetQty, workingDays.size());

        List<DailyPlanAllocation> allocations = new ArrayList<>(workingDays.size());
        List<CapacityWarning> warnings = new ArrayList<>();

        for (int i = 0; i < workingDays.size(); i++) {
            LocalDate date = workingDays.get(i);
            BigDecimal quantity = quantities.get(i);
            allocations.add(new DailyPlanAllocation(date, quantity));

            if (dailyCapacity != null && quantity.compareTo(dailyCapacity) > 0) {
                if (mode == CapacityMode.FINITE) {
                    throw PlanDistributionException.capacityExceeded(date, dailyCapacity, quantity);
                }
                warnings.add(new CapacityWarning(date, dailyCapacity, quantity));
            }
        }
        return new PlanDistribution(allocations, warnings);
    }

    /**
     * 목표 수량을 {@code days}개로 나눈다. 합계는 정확히 보존된다.
     *
     * <p>정수 잔여는 앞쪽 날들에 1씩, 소수 잔여는 첫날에 얹는다.
     */
    private List<BigDecimal> split(BigDecimal targetQty, int days) {
        BigDecimal dayCount = BigDecimal.valueOf(days);

        BigDecimal base = targetQty.divideToIntegralValue(dayCount);
        BigDecimal remainder = targetQty.subtract(base.multiply(dayCount));

        // 정수 잔여 개수 — 이만큼의 날에 1씩 더 준다
        int extraDays = remainder.intValue();
        // 1로 나눠떨어지지 않고 남은 소수분
        BigDecimal fractional = remainder.subtract(BigDecimal.valueOf(extraDays));

        List<BigDecimal> quantities = new ArrayList<>(days);
        for (int i = 0; i < days; i++) {
            BigDecimal quantity = base;
            if (i < extraDays) {
                quantity = quantity.add(BigDecimal.ONE);
            }
            if (i == 0 && fractional.signum() != 0) {
                quantity = quantity.add(fractional);
            }
            quantities.add(quantity);
        }
        return quantities;
    }
}
