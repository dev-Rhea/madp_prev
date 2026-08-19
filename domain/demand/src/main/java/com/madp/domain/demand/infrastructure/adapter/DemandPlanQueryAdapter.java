package com.madp.domain.demand.infrastructure.adapter;

import com.madp.common.api.DemandPlanQueryPort;
import com.madp.common.api.dto.DemandPlanInfo;
import com.madp.domain.demand.domain.entity.DemandPlan;
import com.madp.domain.demand.domain.entity.DemandPlanStatus;
import com.madp.domain.demand.domain.repository.DemandPlanQueryRepository;
import com.madp.domain.demand.domain.repository.DemandPlanRepository;
import com.madp.domain.demand.domain.vo.DemandPlanSearchCondition;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

/**
 * {@link DemandPlanQueryPort}의 demand 측 구현.
 *
 * <p>확정 수요 조회는 페이징 없이 전량을 돌려준다. 한 달치 (채널 × 품목 × 사양) 조합이라
 * 규모가 제한적이고, 월→일 분배는 전체를 봐야 하기 때문이다.
 */
@Component
@Transactional(readOnly = true)
public class DemandPlanQueryAdapter implements DemandPlanQueryPort {

    /** 한 달치 확정 수요 상한. 넘으면 설계를 다시 봐야 한다는 신호다. */
    private static final int MAX_CONFIRMED_PER_MONTH = 50_000;

    private final DemandPlanRepository demandPlanRepository;
    private final DemandPlanQueryRepository demandPlanQueryRepository;

    public DemandPlanQueryAdapter(DemandPlanRepository demandPlanRepository,
                                  DemandPlanQueryRepository demandPlanQueryRepository) {
        this.demandPlanRepository = demandPlanRepository;
        this.demandPlanQueryRepository = demandPlanQueryRepository;
    }

    @Override
    public Optional<DemandPlanInfo> findById(long demandPlanId) {
        return demandPlanRepository.findById(demandPlanId).map(DemandPlanQueryAdapter::toInfo);
    }

    @Override
    public List<DemandPlanInfo> findConfirmedByYearMonth(String yearMonth) {
        DemandPlanSearchCondition condition = new DemandPlanSearchCondition(
                null, null, YearMonth.parse(yearMonth), DemandPlanStatus.CONFIRMED);

        return demandPlanQueryRepository.search(condition, 0, MAX_CONFIRMED_PER_MONTH).stream()
                .map(DemandPlanQueryAdapter::toInfo)
                .toList();
    }

    private static DemandPlanInfo toInfo(DemandPlan plan) {
        return new DemandPlanInfo(
                plan.getId(), plan.getSalesChannelId(), plan.getItemId(), plan.getVariantId(),
                plan.getYearMonth().toString(), plan.getTargetQty(), plan.getConsumedQty(),
                plan.getStatus().isConfirmed());
    }
}
