package com.madp.common.api.calendar;

import java.time.LocalDate;
import java.util.BitSet;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;

/**
 * 가동일을 {@link BitSet}로 들고 있는 캘린더.
 *
 * <p>날짜 하나가 1비트다. 3년치를 담아도 수백 바이트라 파티션마다 복제해도 부담이 없다.
 * {@code Map<LocalDate, Boolean>}이면 같은 구간에 수만 바이트와 해시 조회 비용이 든다.
 * 가동일 역산이 수십만 번 돌기 때문에 이 차이가 배치 시간에 그대로 나타난다.
 *
 * <p><b>비트가 두 벌이다.</b> "비가동일"과 "아직 등록되지 않은 날"은 다르다. 한 벌이면
 * 둘 다 0이 되어 구분할 수 없고, 미등록 구간을 휴일로 오해해 발주일이 실제보다 앞당겨진다.
 * DB에서 적재할 때 구간 안에 빠진 날이 있으면 그 날은 미등록으로 남고, 계산 측이
 * ERR_PP_006으로 끊는다.
 *
 * <p>불변이다. 배치 Step 시작 시 한 번 만들고 이후 읽기만 한다.
 */
public final class BitSetWorkingCalendar implements WorkingCalendar {

    private final LocalDate from;
    private final LocalDate to;
    private final BitSet workingDays;
    private final BitSet registeredDays;

    private BitSetWorkingCalendar(LocalDate from, LocalDate to,
                                  BitSet workingDays, BitSet registeredDays) {
        this.from = from;
        this.to = to;
        this.workingDays = workingDays;
        this.registeredDays = registeredDays;
    }

    /**
     * 가동일 목록으로 만든다. <b>구간 전체가 등록된 것으로 본다</b> — 목록에 없는 날은
     * 미등록이 아니라 비가동일이다.
     *
     * @param from        적재 구간 시작 (포함)
     * @param to          적재 구간 종료 (포함)
     * @param workingDays 가동일. 구간 밖의 날짜는 무시한다
     */
    public static BitSetWorkingCalendar ofWorkingDays(
            LocalDate from, LocalDate to, Collection<LocalDate> workingDays) {

        Objects.requireNonNull(workingDays, "workingDays must not be null");
        BitSet bits = newBitSet(from, to);
        for (LocalDate day : workingDays) {
            if (inRange(from, to, day)) {
                bits.set(indexOf(from, day));
            }
        }
        return new BitSetWorkingCalendar(from, to, bits, allRegistered(from, to));
    }

    /**
     * 비가동일 목록으로 만든다. 구간의 나머지는 전부 가동일이다.
     *
     * <p>휴일만 등록하는 운영 방식(주말 + 공휴일)에 맞는 생성자다.
     *
     * @param nonWorkingDays 비가동일. 구간 밖의 날짜는 무시한다
     */
    public static BitSetWorkingCalendar ofNonWorkingDays(
            LocalDate from, LocalDate to, Collection<LocalDate> nonWorkingDays) {

        Objects.requireNonNull(nonWorkingDays, "nonWorkingDays must not be null");
        BitSet bits = newBitSet(from, to);
        bits.set(0, size(from, to));
        for (LocalDate day : nonWorkingDays) {
            if (inRange(from, to, day)) {
                bits.clear(indexOf(from, day));
            }
        }
        return new BitSetWorkingCalendar(from, to, bits, allRegistered(from, to));
    }

    /**
     * DB에서 읽은 등록 내역으로 만든다. <b>맵에 없는 날은 미등록으로 남는다.</b>
     *
     * <p>{@code CalendarQueryPort} 구현이 쓰는 생성자다. 캘린더가 9월까지만 등록된 상태에서
     * 10월을 계산하려 하면, 그 사실이 여기서 그대로 보존되어 ERR_PP_006으로 드러난다.
     *
     * @param registrations 날짜 → 가동 여부. 구간 밖의 날짜는 무시한다
     */
    public static BitSetWorkingCalendar ofRegistrations(
            LocalDate from, LocalDate to, Map<LocalDate, Boolean> registrations) {

        Objects.requireNonNull(registrations, "registrations must not be null");
        BitSet working = newBitSet(from, to);
        BitSet registered = new BitSet(size(from, to));

        registrations.forEach((day, isWorking) -> {
            if (day != null && inRange(from, to, day)) {
                int index = indexOf(from, day);
                registered.set(index);
                if (Boolean.TRUE.equals(isWorking)) {
                    working.set(index);
                }
            }
        });
        return new BitSetWorkingCalendar(from, to, working, registered);
    }

    private static BitSet allRegistered(LocalDate from, LocalDate to) {
        BitSet registered = new BitSet(size(from, to));
        registered.set(0, size(from, to));
        return registered;
    }

    private static boolean inRange(LocalDate from, LocalDate to, LocalDate day) {
        return !day.isBefore(from) && !day.isAfter(to);
    }

    private static BitSet newBitSet(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw CalendarException.invalidRange(from, to);
        }
        return new BitSet(size(from, to));
    }

    private static int size(LocalDate from, LocalDate to) {
        long days = to.toEpochDay() - from.toEpochDay() + 1;
        if (days > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("calendar range too wide: " + days + " days");
        }
        return (int) days;
    }

    private static int indexOf(LocalDate from, LocalDate date) {
        return (int) (date.toEpochDay() - from.toEpochDay());
    }

    @Override
    public boolean hasData(LocalDate date) {
        Objects.requireNonNull(date, "date must not be null");
        return inRange(from, to, date) && registeredDays.get(indexOf(from, date));
    }

    @Override
    public boolean isWorkingDay(LocalDate date) {
        if (!hasData(date)) {
            throw new IllegalArgumentException("calendar not registered for " + date);
        }
        return workingDays.get(indexOf(from, date));
    }

    @Override
    public LocalDate coverageFrom() {
        return from;
    }

    @Override
    public LocalDate coverageTo() {
        return to;
    }

    /** 적재 구간 전체의 가동일 수. 검증·로깅용. */
    public int totalWorkingDays() {
        return workingDays.cardinality();
    }

    /** 실제로 등록된 날 수. 구간 길이보다 적으면 빠진 날이 있다는 뜻이다. */
    public int registeredDayCount() {
        return registeredDays.cardinality();
    }

    /** 구간 안에 미등록일이 있는지. 적재 직후 검증용. */
    public boolean hasGaps() {
        return registeredDays.cardinality() < size(from, to);
    }
}
