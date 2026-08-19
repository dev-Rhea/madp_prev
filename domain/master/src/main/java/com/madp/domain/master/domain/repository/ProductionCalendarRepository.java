package com.madp.domain.master.domain.repository;

import com.madp.domain.master.domain.entity.ProductionCalendar;

import java.time.LocalDate;
import java.util.List;

/**
 * 생산 캘린더 저장소.
 */
public interface ProductionCalendarRepository {

    List<ProductionCalendar> saveAll(List<ProductionCalendar> calendars);

    /** 구간 조회. 날짜 오름차순. 등록되지 않은 날은 결과에 없다. */
    List<ProductionCalendar> findRange(long plantId, LocalDate from, LocalDate to);

    /** 이미 등록된 날짜만 골라낸다. bulk 등록의 중복 판정(ERR_PP_005)에 쓴다. */
    List<LocalDate> findRegisteredDates(long plantId, List<LocalDate> dates);
}
