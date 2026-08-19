package com.madp.domain.production.infrastructure.persistence;

import com.madp.domain.production.domain.entity.ProductionPlan;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface ProductionPlanJpaRepository extends JpaRepository<ProductionPlan, Long> {

    List<ProductionPlan> findAllByDemandPlanId(Long demandPlanId);

    List<ProductionPlan> findAllByLineIdAndPlanDate(Long lineId, LocalDate planDate);
}
