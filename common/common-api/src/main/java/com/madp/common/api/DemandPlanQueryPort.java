package com.madp.common.api;

import com.madp.common.api.dto.DemandPlanInfo;

import java.util.List;
import java.util.Optional;

/**
 * 수요계획 조회 Port. production이 MPS를 세울 때 근거 수요를 읽는다.
 *
 * <p>production이 demand를 직접 참조하면 ArchUnit에 걸리고 9월 분리 시 순환 의존이 된다.
 */
public interface DemandPlanQueryPort {

    Optional<DemandPlanInfo> findById(long demandPlanId);

    /**
     * 해당 연월의 <b>확정된</b> 수요계획만.
     *
     * <p>월→일 분배(explode)의 입력이다. DRAFT는 언제든 바뀔 수 있어 계획 근거가 될 수 없다.
     *
     * @param yearMonth {@code yyyy-MM}
     */
    List<DemandPlanInfo> findConfirmedByYearMonth(String yearMonth);
}
