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

    /**
     * 지정일 이전 도착 예정 <b>전부</b>. 품목을 가리지 않는다.
     *
     * <p>MRP는 어차피 모든 품목의 입고예정을 알아야 하므로, 품목마다 조회하는 대신
     * 한 번에 읽어 메모리에서 나눈다. 품목 ID 10만 개를 IN 절에 넣는 것도 답이 아니다.
     *
     * <p>날짜로 자르는 이유는 <b>먼 미래의 입고예정이 이 회차와 무관</b>하기 때문이다.
     * 소요 구간 안에서 차감될 수 있는 것만 읽으면 된다.
     */
    List<ScheduledReceipt> findAllArrivingBefore(LocalDate limit);
}
