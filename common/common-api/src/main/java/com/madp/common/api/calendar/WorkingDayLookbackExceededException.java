package com.madp.common.api.calendar;

import java.time.LocalDate;

/**
 * 가동일 역산·순산이 한계 일수를 넘겼다 (ERR_PP_007).
 *
 * <p>캘린더가 전부 휴일로 등록된 구간을 만나면 커서가 영원히 내려간다. {@code max-lookback-days}
 * 로 끊는다.
 *
 * <p><b>주의</b> — 「날짜·수량 계산 규칙」 문서의 예시 코드는 이 상황에 {@code ERR_SC_904}를
 * 던지고 있으나, 904는 "리드타임 미설정 품목"이라 의미가 전혀 다르다. MRP 예외 리포트에
 * 섞이면 원인을 오독하게 되므로 PP 마스터 대역의 신규 코드를 쓴다. 에러 코드 문서에
 * {@code ERR_PP_007} 등재가 필요하다.
 */
public class WorkingDayLookbackExceededException extends CalendarException {

    public static final String CODE = "ERR_PP_007";

    private final LocalDate origin;
    private final int requestedDays;
    private final int maxScanDays;

    WorkingDayLookbackExceededException(LocalDate origin, int requestedDays, int maxScanDays) {
        super(CODE, "could not resolve " + requestedDays + " working day(s) from " + origin
                + " within " + maxScanDays + " calendar days");
        this.origin = origin;
        this.requestedDays = requestedDays;
        this.maxScanDays = maxScanDays;
    }

    public LocalDate origin() {
        return origin;
    }

    public int requestedDays() {
        return requestedDays;
    }

    public int maxScanDays() {
        return maxScanDays;
    }
}
