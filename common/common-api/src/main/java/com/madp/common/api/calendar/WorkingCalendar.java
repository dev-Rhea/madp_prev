package com.madp.common.api.calendar;

import java.time.LocalDate;

/**
 * 특정 Plant의 가동일 정보. <b>이미 조회가 끝난 상태</b>를 표현한다.
 *
 * <p>가동일 역산은 MRP 계산마다 수십만 번 호출된다. 여기서 DB를 때리면 배치가 끝나지 않는다.
 * 그래서 이 인터페이스는 "조회"가 아니라 "적재된 것을 읽는" 계약이다. 구현체는 대상 기간을
 * 한 번에 메모리로 올려두고, 배치에서는 {@code @StepScope}로 파티션마다 한 번만 만든다.
 *
 * <p>Plant 단위로 적재하므로 메서드에 {@code plantId}를 받지 않는다. 인스턴스 자체가
 * 이미 한 Plant에 묶여 있다.
 */
public interface WorkingCalendar {

    /**
     * 해당 날짜의 캘린더가 등록되어 있는지.
     *
     * <p>미등록 구간을 "평일이니까 가동일"로 넘겨짚으면 오차가 조용히 누적된다.
     * 호출자는 {@link #isWorkingDay}를 쓰기 전에 반드시 이 값을 확인하거나,
     * {@link WorkingDayCalculator}처럼 확인해주는 계층을 거쳐야 한다.
     */
    boolean hasData(LocalDate date);

    /**
     * 가동일인지 여부.
     *
     * @throws IllegalArgumentException 캘린더 미등록 구간. 판정 자체가 불가능하다
     */
    boolean isWorkingDay(LocalDate date);

    /** 적재된 구간의 시작일 (포함). */
    LocalDate coverageFrom();

    /** 적재된 구간의 종료일 (포함). */
    LocalDate coverageTo();
}
