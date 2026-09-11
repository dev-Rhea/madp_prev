package com.madp.domain.master.application;

import com.madp.common.api.calendar.BitSetWorkingCalendar;
import com.madp.common.api.calendar.WorkingCalendar;
import com.madp.domain.master.domain.entity.ProductionCalendar;
import com.madp.domain.master.domain.repository.ProductionCalendarRepository;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 캘린더 구간 적재 — <b>캐시에는 계산기가 아니라 등록 내역을 넣는다.</b>
 *
 * <p>이전에는 {@code CalendarService.load()}가 {@link WorkingCalendar}를 그대로 캐싱했다.
 * 구현체 {@link BitSetWorkingCalendar}는 {@code BitSet} 필드에 getter가 없는 final
 * 클래스라 Jackson이 볼 수 있는 속성이 하나도 없고, Redis에는 <b>{@code {}}</b>가
 * 들어갔다. 두 번째 MRP부터 캐시에서 빈 객체를 꺼내 {@code ClassCastException}으로
 * 죽었다. 직렬화기에 타입 정보만 붙였다면 <b>빈 캘린더가 조용히 복원되어</b> 리드타임
 * 역산이 틀렸을 것이다 — 그쪽이 더 나쁘다.
 *
 * <p>계산기에 Jackson 애너테이션을 다는 대신 여기서 값과 계산기를 가른다.
 * {@code common-api}의 계산 커널은 의존 없이 둔다.
 *
 * <p>{@code CalendarService}와 다른 빈인 이유는 프록시다. 같은 클래스 안에서 부르면
 * {@code @Cacheable}이 적용되지 않는다.
 */
@Component
@Transactional(readOnly = true)
public class CalendarSnapshotLoader {

    private final ProductionCalendarRepository calendarRepository;

    public CalendarSnapshotLoader(ProductionCalendarRepository calendarRepository) {
        this.calendarRepository = calendarRepository;
    }

    @Cacheable(cacheNames = CalendarService.CALENDAR_CACHE,
            key = "#plantId + ':' + #from + ':' + #to")
    public CalendarSnapshot load(long plantId, LocalDate from, LocalDate to) {
        Map<LocalDate, Boolean> registrations = new LinkedHashMap<>();
        for (ProductionCalendar calendar : calendarRepository.findRange(plantId, from, to)) {
            registrations.put(calendar.getCalendarDate(), calendar.isWorkingDay());
        }
        return new CalendarSnapshot(from, to, registrations);
    }

    /**
     * 캐시에 들어가는 값. 날짜별 등록 여부와 가동 여부만 담는다.
     *
     * <p><b>빠진 날을 채우지 않는다.</b> 미등록일은 맵에 없고, 조립된 계산기에서도
     * 미등록으로 남는다.
     */
    public record CalendarSnapshot(LocalDate from, LocalDate to,
                                   Map<LocalDate, Boolean> registrations) {

        public WorkingCalendar toCalendar() {
            return BitSetWorkingCalendar.ofRegistrations(from, to, registrations);
        }
    }
}
