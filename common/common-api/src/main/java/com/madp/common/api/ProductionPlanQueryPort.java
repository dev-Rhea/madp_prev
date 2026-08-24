package com.madp.common.api;

import com.madp.common.api.dto.ProductionPlanInfo;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 생산계획 조회 Port. MRP가 최상위 수요를 읽는 통로다.
 *
 * <p>scm이 production을 직접 참조하면 ArchUnit에 걸리고 9월 분리 시 순환 의존이 된다.
 */
public interface ProductionPlanQueryPort {

    Optional<ProductionPlanInfo> findById(long productionPlanId);

    /**
     * 구간의 <b>확정된</b> 생산계획.
     *
     * <p>DRAFT는 언제든 바뀌므로 자재 소요의 근거가 될 수 없다 (ERR_SC_061).
     *
     * @param plantId 공장. MRP는 파티션 단위가 Plant다
     */
    List<ProductionPlanInfo> findConfirmedBetween(long plantId, LocalDate from, LocalDate to);
}
