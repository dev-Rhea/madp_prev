package com.madp.domain.master.api;

import com.madp.common.web.response.ApiResponse;
import com.madp.domain.master.api.dto.CalendarDtos.CalendarBulkRequest;
import com.madp.domain.master.api.dto.CalendarDtos.CalendarDayResponse;
import com.madp.domain.master.application.CalendarService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 생산 캘린더 API — API 명세서 3.1.
 *
 * <pre>
 *   POST /api/v1/calendars   캘린더 bulk 등록   ADMIN   ?overwrite=false
 *   GET  /api/v1/calendars   구간 조회          ALL     ?plantId=&from=&to=   (Redis 캐싱)
 * </pre>
 */
@RestController
@RequestMapping("/api/v1/calendars")
public class CalendarController {

    private final CalendarService calendarService;

    public CalendarController(CalendarService calendarService) {
        this.calendarService = calendarService;
    }

    /**
     * @param overwrite 기본 false — 이미 등록된 날이 있으면 ERR_PP_005로 거부한다.
     *                  정정이 목적이면 명시적으로 켠다
     */
    // @PreAuthorize("hasRole('ADMIN')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Map<String, Object>> registerBulk(
            @Valid @RequestBody CalendarBulkRequest request,
            @RequestParam(defaultValue = "false") boolean overwrite) {

        int saved = calendarService.registerBulk(request, overwrite);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("plantId", request.plantId());
        body.put("savedDays", saved);
        return ApiResponse.ok(body);
    }

    @GetMapping
    public ApiResponse<List<CalendarDayResponse>> findRange(
            @RequestParam long plantId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

        return ApiResponse.ok(calendarService.findRange(plantId, from, to));
    }
}
