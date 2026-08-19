package com.madp.domain.production.domain.repository;

import com.madp.domain.production.domain.entity.ProductionPlan;
import com.madp.domain.production.domain.vo.ProductionPlanSearchCondition;

import java.util.List;

public interface ProductionPlanQueryRepository {

    List<ProductionPlan> search(ProductionPlanSearchCondition condition, long offset, int limit);

    long countBy(ProductionPlanSearchCondition condition);
}
