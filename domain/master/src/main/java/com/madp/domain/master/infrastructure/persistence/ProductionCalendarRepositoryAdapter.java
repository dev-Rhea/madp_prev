package com.madp.domain.master.infrastructure.persistence;

import com.madp.domain.master.domain.entity.ProductionCalendar;
import com.madp.domain.master.domain.repository.ProductionCalendarRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public class ProductionCalendarRepositoryAdapter implements ProductionCalendarRepository {

    private final ProductionCalendarJpaRepository jpaRepository;

    public ProductionCalendarRepositoryAdapter(ProductionCalendarJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public List<ProductionCalendar> saveAll(List<ProductionCalendar> calendars) {
        return jpaRepository.saveAll(calendars);
    }

    @Override
    public List<ProductionCalendar> findRange(long plantId, LocalDate from, LocalDate to) {
        return jpaRepository.findRange(plantId, from, to);
    }

    @Override
    public List<LocalDate> findRegisteredDates(long plantId, List<LocalDate> dates) {
        return dates.isEmpty() ? List.of() : jpaRepository.findRegisteredDates(plantId, dates);
    }
}
