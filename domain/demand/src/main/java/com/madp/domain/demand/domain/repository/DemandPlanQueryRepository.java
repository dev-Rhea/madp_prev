package com.madp.domain.demand.domain.repository;

import com.madp.domain.demand.domain.entity.DemandPlan;
import com.madp.domain.demand.domain.vo.DemandPlanSearchCondition;

import java.util.List;

/**
 * 수요계획 동적 조회. Querydsl 구현체가 infrastructure에 있다.
 */
public interface DemandPlanQueryRepository {

    List<DemandPlan> search(DemandPlanSearchCondition condition, long offset, int limit);

    long countBy(DemandPlanSearchCondition condition);
}
