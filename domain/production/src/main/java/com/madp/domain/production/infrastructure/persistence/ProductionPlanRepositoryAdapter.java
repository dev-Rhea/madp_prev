package com.madp.domain.production.infrastructure.persistence;

import com.madp.domain.production.domain.entity.ProductionPlan;
import com.madp.domain.production.domain.repository.ProductionPlanRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public class ProductionPlanRepositoryAdapter implements ProductionPlanRepository {

    private final ProductionPlanJpaRepository jpaRepository;

    public ProductionPlanRepositoryAdapter(ProductionPlanJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public ProductionPlan save(ProductionPlan plan) {
        return jpaRepository.save(plan);
    }

    @Override
    public ProductionPlan saveAndFlush(ProductionPlan plan) {
        return jpaRepository.saveAndFlush(plan);
    }

    @Override
    public List<ProductionPlan> saveAll(List<ProductionPlan> plans) {
        return jpaRepository.saveAll(plans);
    }

    @Override
    public Optional<ProductionPlan> findById(Long id) {
        return jpaRepository.findById(id);
    }

    @Override
    public void delete(ProductionPlan plan) {
        jpaRepository.delete(plan);
    }

    @Override
    public List<ProductionPlan> findByDemandPlanId(Long demandPlanId) {
        return demandPlanId == null ? List.of() : jpaRepository.findAllByDemandPlanId(demandPlanId);
    }

    @Override
    public List<ProductionPlan> findByLineAndDate(Long lineId, LocalDate planDate) {
        return lineId == null ? List.of() : jpaRepository.findAllByLineIdAndPlanDate(lineId, planDate);
    }
}
