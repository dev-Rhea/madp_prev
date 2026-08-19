package com.madp.common.api.calendar;

import java.time.LocalDate;

/**
 * 생산 캘린더 관련 오류 (ERR_PP_006).
 *
 * <p>미등록 구간과 잘못된 기간(from &gt; to) 둘 다 "캘린더 기간이 유효하지 않다"는 같은
 * 코드로 응답한다. 구분이 필요한 쪽은 클라이언트가 아니라 로그이므로 메시지로 나눈다.
 */
public class CalendarException extends RuntimeException {

    public static final String CODE = "ERR_PP_006";

    private final String errorCode;

    protected CalendarException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    static CalendarException missingData(LocalDate date, WorkingCalendar calendar) {
        return new CalendarException(CODE, "calendar not registered for " + date
                + " (coverage " + calendar.coverageFrom() + " ~ " + calendar.coverageTo() + ")");
    }

    static CalendarException invalidRange(LocalDate from, LocalDate to) {
        return new CalendarException(CODE, "invalid calendar range: " + from + " > " + to);
    }

    public String errorCode() {
        return errorCode;
    }
}
