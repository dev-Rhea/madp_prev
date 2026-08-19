package com.madp.domain.demand.infrastructure.persistence;

import com.madp.domain.demand.domain.entity.DemandPlan;
import com.madp.domain.demand.domain.repository.DemandPlanRepository;
import org.springframework.stereotype.Repository;

import java.time.YearMonth;
import java.util.Optional;

@Repository
public class DemandPlanRepositoryAdapter implements DemandPlanRepository {

    private final DemandPlanJpaRepository jpaRepository;

    public DemandPlanRepositoryAdapter(DemandPlanJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public DemandPlan save(DemandPlan demandPlan) {
        return jpaRepository.save(demandPlan);
    }

    @Override
    public Optional<DemandPlan> findById(Long id) {
        return jpaRepository.findById(id);
    }

    @Override
    public void delete(DemandPlan demandPlan) {
        jpaRepository.delete(demandPlan);
    }

    @Override
    public boolean existsByUniqueKey(Long salesChannelId, Long itemId,
                                     Long variantId, YearMonth yearMonth) {
        return jpaRepository.existsByUniqueKey(salesChannelId, itemId, variantId, yearMonth);
    }
}
