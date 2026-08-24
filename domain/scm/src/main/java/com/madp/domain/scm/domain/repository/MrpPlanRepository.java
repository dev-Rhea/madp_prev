package com.madp.domain.scm.domain.repository;

import com.madp.domain.scm.domain.entity.MrpPlan;

import java.util.List;
import java.util.Optional;

/**
 * MRP 회차 저장소.
 */
public interface MrpPlanRepository {

    MrpPlan save(MrpPlan plan);

    Optional<MrpPlan> findById(Long mrpPlanId);

    /** 특정 생산계획에 대해 실행된 회차들. 최신순 — 회차 비교의 출발점이다. */
    List<MrpPlan> findByProductionPlanId(Long productionPlanId);

    /** 가장 최근 회차. 조회 API가 회차를 지정하지 않았을 때의 기본값이다. */
    Optional<MrpPlan> findLatest(Long productionPlanId);
}
