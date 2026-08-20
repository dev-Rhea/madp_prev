package com.madp.domain.scm.domain.repository;

import com.madp.domain.scm.domain.entity.ScheduledReceipt;

import java.time.LocalDate;
import java.util.List;

public interface ScheduledReceiptRepository {

    ScheduledReceipt save(ScheduledReceipt receipt);

    List<ScheduledReceipt> search(Long itemId, LocalDate from, LocalDate to);

    /**
     * 소요일 이전에 도착하는 입고예정.
     *
     * <p>MRP가 순소요량에서 차감할 물량이다. 소요일 당일 도착은 늦으므로 제외된다.
     */
    List<ScheduledReceipt> findArrivingBefore(Long itemId, LocalDate requireDate);
}
