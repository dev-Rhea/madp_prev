package com.madp.common.api.calendar;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 가동일 기준 날짜 계산. Lead Time Offsetting과 월→일 분배가 전부 여기에 얹힌다.
 *
 * <p><b>착수일 포함, 소요일 제외</b> — 리드타임 역산의 핵심 규칙이다.
 * <pre>
 *   require_date = 9/15, lead_time = 3 가동일
 *
 *   가동일:  9/10  9/11  9/12  9/15      (9/13~14 비가동)
 *            └─3─┘ └─2─┘ └─1─┘   ↑
 *                                 소요일 (제외)
 *   order_release_date = 9/10
 * </pre>
 * 검산 — 9/10 착수하여 9/10·9/11·9/12 세 가동일을 쓰면 9/12에 끝나고, 9/15 생산 개시
 * 전에 자재가 확보된다.
 *
 * <p><b>미등록 구간은 예외로 끊는다.</b> "평일이니 가동일이겠지"로 넘어가면 오차가 조용히
 * 누적되어 나중에 원인을 찾을 수 없다. 캘린더가 없는 날을 만나면 즉시 ERR_PP_006이다.
 *
 * <p><b>무한루프 방어</b> — 캘린더가 전부 휴일인 구간에서는 커서가 영원히 내려간다.
 * {@code madp.master.calendar.max-lookback-days}로 끊는다.
 *
 * <p>이 클래스는 DB·Spring에 의존하지 않는다. 캘린더는 {@link WorkingCalendar}로 주입받고,
 * 구현체가 이미 메모리에 적재된 상태를 보장한다.
 */
public final class WorkingDayCalculator {

    /** {@code madp.master.calendar.max-lookback-days} 기본값. */
    public static final int DEFAULT_MAX_SCAN_DAYS = 365;

    private final WorkingCalendar calendar;
    private final int maxScanDays;

    public WorkingDayCalculator(WorkingCalendar calendar) {
        this(calendar, DEFAULT_MAX_SCAN_DAYS);
    }

    /**
     * @param maxScanDays 가동일 하나를 찾기 위해 훑을 수 있는 최대 달력일. 초과 시 ERR_PP_007
     */
    public WorkingDayCalculator(WorkingCalendar calendar, int maxScanDays) {
        this.calendar = Objects.requireNonNull(calendar, "calendar must not be null");
        if (maxScanDays < 1) {
            throw new IllegalArgumentException("maxScanDays must be at least 1: " + maxScanDays);
        }
        this.maxScanDays = maxScanDays;
    }

    /**
     * 가동일 기준 역산. 생산 리드타임(WO)에 쓴다.
     *
     * <p>구매 리드타임(PO)은 달력일 기준이므로 이 메서드를 쓰지 않고
     * {@code requireDate.minusDays(leadTimeDays)}를 쓴다. 공급업체와 운송은 우리 공장
     * 캘린더와 무관하기 때문이다. 이 구분을 놓치면 구매 자재의 발주일이 실제보다 이르게 나온다.
     *
     * @param from 기준일 (소요일). 이 날 자체는 소비하지 않는다
     * @param days 소요 가동일 수. 0이면 {@code from}을 그대로 반환한다
     * @throws IllegalArgumentException              {@code days}가 음수
     * @throws CalendarException                     캘린더 미등록 구간 (ERR_PP_006)
     * @throws WorkingDayLookbackExceededException   역산 한계 초과 (ERR_PP_007)
     */
    public LocalDate minusWorkingDays(LocalDate from, int days) {
        return shift(from, days, -1);
    }

    /**
     * 가동일 기준 순산. 착수일로부터 소요 가동일을 소비한 뒤의 날짜를 구한다.
     *
     * @see #minusWorkingDays(LocalDate, int)
     */
    public LocalDate plusWorkingDays(LocalDate from, int days) {
        return shift(from, days, 1);
    }

    private LocalDate shift(LocalDate from, int days, int step) {
        Objects.requireNonNull(from, "from must not be null");
        if (days < 0) {
            // 리드타임 음수는 ERR_SC_004로 품목 등록 단계에서 이미 걸러진다.
            // 여기까지 왔다면 호출 측 버그이므로 비즈니스 예외가 아니라 계약 위반으로 다룬다.
            throw new IllegalArgumentException("days must not be negative: " + days);
        }
        if (days == 0) {
            return from;
        }

        LocalDate cursor = from;
        int remaining = days;
        int scanned = 0;

        while (remaining > 0) {
            cursor = cursor.plusDays(step);
            if (++scanned > maxScanDays) {
                throw new WorkingDayLookbackExceededException(from, days, maxScanDays);
            }
            requireData(cursor);
            if (calendar.isWorkingDay(cursor)) {
                remaining--;
            }
        }
        return cursor;
    }

    /**
     * @throws CalendarException 캘린더 미등록 구간 (ERR_PP_006)
     */
    public boolean isWorkingDay(LocalDate date) {
        Objects.requireNonNull(date, "date must not be null");
        requireData(date);
        return calendar.isWorkingDay(date);
    }

    /**
     * 구간의 가동일 수. 양 끝을 모두 포함한다.
     *
     * <p>월→일 분배에서 분모가 되는 값이다.
     *
     * @throws CalendarException {@code from > to}이거나 미등록 구간을 포함 (ERR_PP_006)
     */
    public int countWorkingDays(LocalDate from, LocalDate to) {
        Objects.requireNonNull(from, "from must not be null");
        Objects.requireNonNull(to, "to must not be null");
        if (from.isAfter(to)) {
            throw CalendarException.invalidRange(from, to);
        }

        int count = 0;
        for (LocalDate cursor = from; !cursor.isAfter(to); cursor = cursor.plusDays(1)) {
            requireData(cursor);
            if (calendar.isWorkingDay(cursor)) {
                count++;
            }
        }
        return count;
    }

    /**
     * 해당 월의 가동일을 날짜 오름차순으로 반환한다.
     *
     * <p>월 계획을 일 단위로 쪼갤 때 쓴다. 잔여 수량을 앞쪽 가동일부터 배분해야 하므로
     * (월말에 몰면 납기 리스크가 커진다) 순서가 보장되어야 한다.
     *
     * @throws CalendarException 해당 월에 미등록 구간이 있음 (ERR_PP_006)
     */
    public List<LocalDate> workingDaysOf(YearMonth yearMonth) {
        Objects.requireNonNull(yearMonth, "yearMonth must not be null");

        LocalDate last = yearMonth.atEndOfMonth();
        List<LocalDate> result = new ArrayList<>(last.getDayOfMonth());
        for (LocalDate cursor = yearMonth.atDay(1); !cursor.isAfter(last); cursor = cursor.plusDays(1)) {
            requireData(cursor);
            if (calendar.isWorkingDay(cursor)) {
                result.add(cursor);
            }
        }
        return List.copyOf(result);
    }

    /**
     * 해당 날짜가 가동일이면 그대로, 아니면 이후 첫 가동일.
     *
     * <p>비가동일에 떨어진 계획을 앞당기지 않고 뒤로 미룰 때 쓴다.
     */
    public LocalDate nextWorkingDayOnOrAfter(LocalDate date) {
        return scanFrom(date, 1);
    }

    /**
     * 해당 날짜가 가동일이면 그대로, 아니면 직전 가동일.
     *
     * <p>입고 마감일을 구할 때처럼 <b>늦어질 수 없는</b> 방향으로 보정할 때 쓴다.
     */
    public LocalDate lastWorkingDayOnOrBefore(LocalDate date) {
        return scanFrom(date, -1);
    }

    private LocalDate scanFrom(LocalDate date, int step) {
        Objects.requireNonNull(date, "date must not be null");

        LocalDate cursor = date;
        int scanned = 0;
        while (true) {
            requireData(cursor);
            if (calendar.isWorkingDay(cursor)) {
                return cursor;
            }
            if (++scanned > maxScanDays) {
                throw new WorkingDayLookbackExceededException(date, 1, maxScanDays);
            }
            cursor = cursor.plusDays(step);
        }
    }

    private void requireData(LocalDate date) {
        if (!calendar.hasData(date)) {
            throw CalendarException.missingData(date, calendar);
        }
    }

    public int maxScanDays() {
        return maxScanDays;
    }
}
