package com.madp.domain.master.api.dto;

import com.madp.domain.master.domain.entity.ProductionCalendar;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDate;
import java.util.List;

/** 생산 캘린더 요청·응답. */
public final class CalendarDtos {

    private CalendarDtos() {
    }

    /**
     * 하루치 등록 항목.
     *
     * <p>{@code isWorkingDay}는 boolean이라 JSON 직렬화 시 접두사가 떨어지기 쉬워
     * 이름을 명시한다. 명세서 필드명과 어긋나면 조용히 false로 들어온다.
     */
    public record CalendarDayRequest(
            @NotNull LocalDate date,
            @JsonProperty("isWorkingDay") boolean isWorkingDay,
            @Size(max = 20) String shift,
            @Size(max = 20) String dayType) {
    }

    /**
     * bulk 등록 요청 — {@code POST /api/v1/calendars}.
     *
     * <p>명세서는 {@code yearMonth}도 받지만, 실제로 필요한 건 날짜 목록뿐이다.
     * 월을 따로 받으면 목록과 어긋날 때 어느 쪽을 믿을지 정해야 한다.
     */
    public record CalendarBulkRequest(
            @NotNull Long plantId,
            @NotEmpty @Valid List<CalendarDayRequest> days) {
    }

    public record CalendarDayResponse(
            Long plantId,
            LocalDate date,
            @JsonProperty("isWorkingDay") boolean isWorkingDay,
            String shift,
            String dayType) {

        public static CalendarDayResponse from(ProductionCalendar calendar) {
            return new CalendarDayResponse(
                    calendar.getPlantId(), calendar.getCalendarDate(),
                    calendar.isWorkingDay(), calendar.getShift(), calendar.getDayType());
        }
    }
}
