package com.madp.domain.production.infrastructure.adapter;

import com.madp.common.api.ProductionPlanQueryPort;
import com.madp.common.api.dto.ProductionPlanInfo;
import com.madp.domain.production.domain.entity.ProductionPlan;
import com.madp.domain.production.domain.entity.ProductionPlanStatus;
import com.madp.domain.production.domain.repository.ProductionPlanQueryRepository;
import com.madp.domain.production.domain.repository.ProductionPlanRepository;
import com.madp.domain.production.domain.vo.ProductionPlanSearchCondition;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * {@link ProductionPlanQueryPort}의 production 측 구현.
 *
 * <p>MRP가 최상위 수요를 읽는 경로다. 9월 분리 시 이 클래스만 교체된다.
 */
@Component
@Transactional(readOnly = true)
public class ProductionPlanQueryAdapter implements ProductionPlanQueryPort {

    /**
     * 한 회차 MRP가 볼 수 있는 생산계획 상한.
     *
     * <p>넘으면 기간을 좁히거나 Plant별로 나눠 돌려야 한다는 신호다 —
     * 조용히 잘린 결과로 자재를 계산하면 안 된다.
     */
    private static final int MAX_PLANS_PER_RUN = 100_000;

    private final ProductionPlanRepository planRepository;
    private final ProductionPlanQueryRepository planQueryRepository;

    public ProductionPlanQueryAdapter(ProductionPlanRepository planRepository,
                                      ProductionPlanQueryRepository planQueryRepository) {
        this.planRepository = planRepository;
        this.planQueryRepository = planQueryRepository;
    }

    @Override
    public Optional<ProductionPlanInfo> findById(long productionPlanId) {
        return planRepository.findById(productionPlanId).map(ProductionPlanQueryAdapter::toInfo);
    }

    @Override
    public List<ProductionPlanInfo> findConfirmedBetween(long plantId,
                                                         LocalDate from, LocalDate to) {
        ProductionPlanSearchCondition condition = new ProductionPlanSearchCondition(
                plantId, null, from, to, ProductionPlanStatus.CONFIRMED);

        long total = planQueryRepository.countBy(condition);
        if (total > MAX_PLANS_PER_RUN) {
            throw new IllegalStateException(
                    "too many confirmed production plans for one MRP run: " + total
                            + " (limit " + MAX_PLANS_PER_RUN + ") — narrow the target period");
        }
        return planQueryRepository.search(condition, 0, MAX_PLANS_PER_RUN).stream()
                .map(ProductionPlanQueryAdapter::toInfo)
                .toList();
    }

    private static ProductionPlanInfo toInfo(ProductionPlan plan) {
        return new ProductionPlanInfo(
                plan.getId(), plan.getPlantId(), plan.getLineId(), plan.getItemId(),
                plan.getVariantId(), plan.getPlanDate(), plan.getPlannedQty(),
                plan.getStatus().isConfirmed());
    }
}
