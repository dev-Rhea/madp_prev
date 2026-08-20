package com.madp.domain.scm.infrastructure.persistence;

import com.madp.domain.scm.domain.entity.ScheduledReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface ScheduledReceiptJpaRepository extends JpaRepository<ScheduledReceipt, Long> {

    List<ScheduledReceipt> findAllByItemIdAndExpectedDateLessThanOrderByExpectedDateAsc(
            Long itemId, LocalDate requireDate);
}
