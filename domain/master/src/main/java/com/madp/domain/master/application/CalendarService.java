package com.madp.domain.master.application;

import com.madp.common.api.CalendarQueryPort;
import com.madp.common.api.calendar.BitSetWorkingCalendar;
import com.madp.common.api.calendar.WorkingCalendar;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.domain.master.api.dto.CalendarDtos.CalendarDayRequest;
import com.madp.domain.master.api.dto.CalendarDtos.CalendarDayResponse;
import com.madp.domain.master.api.dto.CalendarDtos.CalendarBulkRequest;
import com.madp.domain.master.domain.entity.ProductionCalendar;
import com.madp.domain.master.domain.repository.MasterRepositories;
import com.madp.domain.master.domain.repository.ProductionCalendarRepository;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 생산 캘린더 등록·조회, 그리고 {@link CalendarQueryPort} 구현.
 *
 * <p><b>이 클래스가 8/14 알고리즘과 실제 데이터를 잇는 마지막 연결부다.</b>
 * {@code WorkingDayCalculator}는 {@code WorkingCalendar}만 알면 되고, 그 구현을 DB에서
 * 채워주는 것이 {@link #load}다. scm의 Lead Time Offsetting과 production의 월→일 분배가
 * 이 Port로 캘린더를 받는다.
 *
 * <p><b>캐싱 키는 월 단위다</b>({@code master:calendar:{plantId}:{yearMonth}}).
 * 날짜 단위로 캐싱하면 키가 수천 개가 되고, 연 단위면 한 날짜만 바뀌어도 통째로 무효화된다.
 * 캘린더 정정은 보통 월 단위로 일어나므로 월이 자연스러운 경계다.
 */
@Service
@Transactional(readOnly = true)
public class CalendarService implements CalendarQueryPort {

    /** TTL 24h는 {@code CacheNames.ttls()}가 준다. */
    public static final String CALENDAR_CACHE = com.madp.common.jpa.CacheNames.CALENDAR;

    private final ProductionCalendarRepository calendarRepository;
    private final MasterRepositories.Plants plants;

    public CalendarService(ProductionCalendarRepository calendarRepository,
                           MasterRepositories.Plants plants) {
        this.calendarRepository = calendarRepository;
        this.plants = plants;
    }

    /**
     * 캘린더 bulk 등록.
     *
     * <p><b>이미 등록된 날짜가 하나라도 있으면 전체를 거부한다</b>(ERR_PP_005). 부분 성공은
     * 호출자를 혼란스럽게 하고, 어디까지 들어갔는지 확인하려면 다시 조회해야 한다.
     * 정정이 목적이라면 그 의도를 분명히 밝히도록 {@code overwrite}를 켜야 한다.
     *
     * @param overwrite true면 기존 등록을 덮어쓴다
     * @return 저장된 일수
     * @throws BusinessException 공장 없음(ERR_PP_001), 중복 등록(ERR_PP_005), 요청 오류(ERR_PP_006)
     */
    @Transactional
    @CacheEvict(cacheNames = CALENDAR_CACHE, allEntries = true)
    public int registerBulk(CalendarBulkRequest request, boolean overwrite) {
        long plantId = request.plantId();
        requirePlant(plantId);

        List<CalendarDayRequest> days = request.days();
        if (days == null || days.isEmpty()) {
            throw new BusinessException(ErrorCode.ERR_PP_006, "days must not be empty")
                    .onField("days");
        }
        rejectDuplicateDatesInRequest(days);

        List<LocalDate> dates = days.stream().map(CalendarDayRequest::date).toList();
        if (!overwrite) {
            List<LocalDate> already = calendarRepository.findRegisteredDates(plantId, dates);
            if (!already.isEmpty()) {
                throw new BusinessException(ErrorCode.ERR_PP_005)
                        .onField("days")
                        .with("alreadyRegistered", already.stream().map(LocalDate::toString).toList());
            }
        }

        List<ProductionCalendar> entities = new ArrayList<>(days.size());
        for (CalendarDayRequest day : days) {
            entities.add(ProductionCalendar.create(
                    plantId, day.date(), day.isWorkingDay(), day.shift(), day.dayType()));
        }
        return calendarRepository.saveAll(entities).size();
    }

    /**
     * 구간 조회.
     *
     * @throws BusinessException from &gt; to (ERR_PP_006)
     */
    public List<CalendarDayResponse> findRange(long plantId, LocalDate from, LocalDate to) {
        requireValidRange(from, to);
        return calendarRepository.findRange(plantId, from, to).stream()
                .map(CalendarDayResponse::from)
                .toList();
    }

    /**
     * {@link CalendarQueryPort} 구현 — 구간 전체를 한 번에 적재한다.
     *
     * <p>결과는 월 단위로 캐싱된다. 배치가 파티션마다 이 메서드를 부르므로 캐시가 없으면
     * 같은 구간을 반복 조회한다.
     *
     * <p><b>빠진 날을 채우지 않는다.</b> 등록되지 않은 날은 미등록으로 남아
     * {@code WorkingDayCalculator}가 ERR_PP_006으로 끊는다. 여기서 평일=가동일 같은
     * 기본값을 넣으면 오차가 조용히 누적된다.
     */
    @Override
    @Cacheable(cacheNames = CALENDAR_CACHE, key = "#plantId + ':' + #from + ':' + #to")
    public WorkingCalendar load(long plantId, LocalDate from, LocalDate to) {
        requireValidRange(from, to);

        Map<LocalDate, Boolean> registrations = new LinkedHashMap<>();
        for (ProductionCalendar calendar : calendarRepository.findRange(plantId, from, to)) {
            registrations.put(calendar.getCalendarDate(), calendar.isWorkingDay());
        }
        return BitSetWorkingCalendar.ofRegistrations(from, to, registrations);
    }

    private void rejectDuplicateDatesInRequest(List<CalendarDayRequest> days) {
        Set<LocalDate> seen = new HashSet<>();
        for (CalendarDayRequest day : days) {
            if (day.date() == null) {
                throw new BusinessException(ErrorCode.ERR_PP_006, "date is required")
                        .onField("days");
            }
            if (!seen.add(day.date())) {
                throw new BusinessException(ErrorCode.ERR_PP_005)
                        .onField("days")
                        .with("duplicatedDate", day.date().toString());
            }
        }
    }

    private void requireValidRange(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new BusinessException(ErrorCode.ERR_PP_006, "from and to are required");
        }
        if (from.isAfter(to)) {
            throw new BusinessException(ErrorCode.ERR_PP_006)
                    .with("from", from.toString())
                    .with("to", to.toString());
        }
    }

    private void requirePlant(long plantId) {
        if (plants.findById(plantId).isEmpty()) {
            throw new BusinessException(ErrorCode.ERR_PP_001).with("plantId", plantId);
        }
    }
}
