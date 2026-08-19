package com.madp.domain.demand.domain.repository;

import com.madp.domain.demand.domain.entity.DemandPlan;

import java.time.YearMonth;
import java.util.Optional;

/**
 * 수요계획 저장소.
 */
public interface DemandPlanRepository {

    DemandPlan save(DemandPlan demandPlan);

    Optional<DemandPlan> findById(Long id);

    void delete(DemandPlan demandPlan);

    /**
     * 중복 판정 (ERR_DM_001).
     *
     * <p>UNIQUE 제약이 최종 방어선이지만, 그것만 믿으면 DB 예외를 잡아 코드로 번역해야
     * 하고 메시지가 불친절해진다. 등록 전에 확인해 명확한 409를 돌려준다.
     *
     * @param variantId null 허용 — 사양 미지정 계획도 중복 대상이다
     */
    boolean existsByUniqueKey(Long salesChannelId, Long itemId, Long variantId, YearMonth yearMonth);
}
