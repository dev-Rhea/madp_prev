package com.madp.domain.master.infrastructure.persistence;

import com.madp.domain.master.domain.entity.ProductionCalendar;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface ProductionCalendarJpaRepository
        extends JpaRepository<ProductionCalendar, ProductionCalendar.CalendarKey> {

    @Query("""
            select c from ProductionCalendar c
            where c.id.plantId = :plantId
              and c.id.calendarDate between :from and :to
            order by c.id.calendarDate asc
            """)
    List<ProductionCalendar> findRange(@Param("plantId") long plantId,
                                       @Param("from") LocalDate from,
                                       @Param("to") LocalDate to);

    @Query("""
            select c.id.calendarDate from ProductionCalendar c
            where c.id.plantId = :plantId
              and c.id.calendarDate in :dates
            """)
    List<LocalDate> findRegisteredDates(@Param("plantId") long plantId,
                                        @Param("dates") Collection<LocalDate> dates);
}
