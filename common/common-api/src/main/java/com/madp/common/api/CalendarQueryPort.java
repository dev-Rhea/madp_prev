package com.madp.common.api;

import com.madp.common.api.calendar.WorkingCalendar;

import java.time.LocalDate;

/**
 * 가동 캘린더 조회 Port. 도메인 간 경계를 넘는 유일한 통로다.
 *
 * <p>캘린더 <b>데이터</b>는 master가 소유하고, <b>계산</b>은 scm(Lead Time Offsetting)과
 * production(월→일 분배)이 한다. 소비 측이 master를 직접 참조하면 ArchUnit에 걸리고
 * 9월 분리 시 순환 의존이 되므로, 이 인터페이스를 경유한다.
 *
 * <p><b>구간 전체를 한 번에 적재해 돌려준다.</b> 날짜 하나씩 묻는 API였다면 MRP 배치가
 * 수십만 번 조회하게 된다. 반환 타입이 {@link WorkingCalendar}인 것 자체가 "이미 메모리에
 * 올라온 상태"라는 계약이다.
 *
 * <p>9월에는 구현체가 Read-Model 조회 또는 Feign Client로 바뀐다. 소비 측 코드는 그대로다.
 */
public interface CalendarQueryPort {

    /**
     * 지정 구간의 가동 캘린더를 적재해 반환한다.
     *
     * <p>구간 안에 등록되지 않은 날이 있으면 그 날은 <b>미등록</b>으로 남는다.
     * {@link WorkingCalendar#hasData}가 false를 돌려주고, 계산 측이 ERR_PP_006으로 끊는다.
     * 여기서 임의로 평일=가동일 기본값을 채우지 않는다 — 오차가 조용히 누적된다.
     *
     * @param plantId 공장
     * @param from    시작일 (포함)
     * @param to      종료일 (포함)
     */
    WorkingCalendar load(long plantId, LocalDate from, LocalDate to);
}
