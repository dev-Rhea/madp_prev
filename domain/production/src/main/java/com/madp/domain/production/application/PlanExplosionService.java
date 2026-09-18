package com.madp.domain.production.application;

import com.madp.common.api.CalendarQueryPort;
import com.madp.common.api.DemandPlanQueryPort;
import com.madp.common.api.calendar.WorkingCalendar;
import com.madp.common.api.calendar.WorkingDayCalculator;
import com.madp.common.api.dto.DemandPlanInfo;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.domain.production.domain.entity.ProductionPlan;
import com.madp.domain.production.domain.repository.ProductionPlanRepository;
import com.madp.domain.production.domain.service.DailyPlanDistributor;
import com.madp.domain.production.domain.service.ForecastConsumptionCalculator;
import com.madp.domain.production.domain.service.PlanDistributionException;
import com.madp.domain.production.domain.vo.DailyPlanAllocation;
import com.madp.domain.production.domain.vo.PlanDistribution;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * 월 단위 확정 수요 → 일 단위 생산계획 (MPS 생성).
 *
 * <p>준비 기간과 8/19에 만든 순수 계산기 두 개를 실제 데이터에 연결하는 자리다.
 * <ul>
 *   <li>{@link ForecastConsumptionCalculator} — 예측과 확정 수요의 이중 계상 방지</li>
 *   <li>{@link DailyPlanDistributor} — 가동일 균등 분배, 잔여 FRONT_LOADED</li>
 *   <li>{@link WorkingDayCalculator} — 캘린더에서 가동일 목록</li>
 * </ul>
 *
 * <p><b>확정 수요만 대상이다.</b> DRAFT는 언제든 바뀌므로 계획 근거가 될 수 없다.
 *
 * <p><b>라인은 배정하지 않는다.</b> 어느 라인에서 만들지는 능력 검토(RCCP, 9월)의 몫이다.
 * 8월에는 계획 수량과 날짜만 잡고, 라인 배정은 별도로 한다.
 *
 * <p><b>재실행하면 기존 계획을 지우고 다시 만든다.</b> 분배는 결정적이므로 같은 입력이면
 * 같은 결과가 나온다. diff를 계산하는 대신 통째로 교체하는 편이 단순하고, 무엇보다
 * <b>두 번 실행했을 때 수량이 두 배가 되는 사고를 구조적으로 막는다.</b>
 */
@Service
@Transactional(readOnly = true)
public class PlanExplosionService {

    private final DemandPlanQueryPort demandPlanQueryPort;
    private final CalendarQueryPort calendarQueryPort;
    private final ProductionPlanRepository planRepository;
    private final DailyPlanDistributor distributor;
    private final ForecastConsumptionCalculator consumptionCalculator;

    public PlanExplosionService(DemandPlanQueryPort demandPlanQueryPort,
                                @MasterData CalendarQueryPort calendarQueryPort,
                                ProductionPlanRepository planRepository,
                                DailyPlanDistributor distributor,
                                ForecastConsumptionCalculator consumptionCalculator) {
        this.demandPlanQueryPort = demandPlanQueryPort;
        this.calendarQueryPort = calendarQueryPort;
        this.planRepository = planRepository;
        this.distributor = distributor;
        this.consumptionCalculator = consumptionCalculator;
    }

    /**
     * 해당 월의 확정 수요를 가동일에 분배해 생산계획을 만든다.
     *
     * @return 생성 요약
     * @throws BusinessException 가동일 없음(ERR_PP_015), 캘린더 미등록(ERR_PP_006)
     */
    @Transactional
    public ExplosionResult explode(long plantId, YearMonth yearMonth) {
        List<LocalDate> workingDays = workingDaysOf(plantId, yearMonth);
        if (workingDays.isEmpty()) {
            throw new BusinessException(ErrorCode.ERR_PP_015)
                    .with("plantId", plantId)
                    .with("yearMonth", yearMonth.toString());
        }

        List<DemandPlanInfo> demands =
                demandPlanQueryPort.findConfirmedByYearMonth(yearMonth.toString());
        if (demands.isEmpty()) {
            return new ExplosionResult(yearMonth.toString(), 0, 0, workingDays.size(),
                    BigDecimal.ZERO);
        }

        List<ProductionPlan> created = new ArrayList<>();
        BigDecimal totalQty = BigDecimal.ZERO;

        for (DemandPlanInfo demand : demands) {
            // 이중 계상 방지 — 확정 수요가 소진한 예측은 빼고 총수요를 낸다
            BigDecimal grossDemand = consumptionCalculator
                    .consume(demand.targetQty(), demand.consumedQty(), BigDecimal.ZERO)
                    .grossDemand();

            if (grossDemand.signum() <= 0) {
                continue;   // 전량 소진된 예측은 생산계획을 만들지 않는다
            }

            replaceExisting(demand.demandPlanId());

            PlanDistribution distribution = distribute(grossDemand, workingDays);
            for (DailyPlanAllocation allocation : distribution.allocations()) {
                if (allocation.quantity().signum() <= 0) {
                    continue;   // 수량 0인 날은 행을 만들지 않는다
                }
                created.add(ProductionPlan.create(
                        plantId, null, demand.itemId(), demand.variantId(),
                        demand.demandPlanId(), allocation.date(), allocation.quantity()));
            }
            totalQty = totalQty.add(distribution.totalQuantity());
        }

        planRepository.saveAll(created);
        return new ExplosionResult(yearMonth.toString(), demands.size(), created.size(),
                workingDays.size(), totalQty);
    }

    /**
     * 같은 수요계획으로 만들어진 기존 계획을 제거한다.
     *
     * <p>확정된 계획이 하나라도 있으면 지우지 않고 거부한다 — 이미 MRP가 그 계획을
     * 근거로 자재를 계산했을 수 있다.
     *
     * @throws BusinessException 확정된 계획 존재 (ERR_PP_011)
     */
    private void replaceExisting(Long demandPlanId) {
        List<ProductionPlan> existing = planRepository.findByDemandPlanId(demandPlanId);
        for (ProductionPlan plan : existing) {
            if (plan.getStatus().isConfirmed()) {
                throw new BusinessException(ErrorCode.ERR_PP_011)
                        .with("demandPlanId", demandPlanId)
                        .with("productionPlanId", plan.getId())
                        .with("reason", "confirmed plan cannot be replaced by re-explosion");
            }
        }
        existing.forEach(planRepository::delete);
    }

    private PlanDistribution distribute(BigDecimal qty, List<LocalDate> workingDays) {
        try {
            return distributor.distribute(qty, workingDays);
        } catch (PlanDistributionException e) {
            throw new BusinessException(ErrorCode.from(e.errorCode()), e.getMessage());
        }
    }

    private List<LocalDate> workingDaysOf(long plantId, YearMonth yearMonth) {
        WorkingCalendar calendar = calendarQueryPort.load(
                plantId, yearMonth.atDay(1), yearMonth.atEndOfMonth());
        return new WorkingDayCalculator(calendar).workingDaysOf(yearMonth);
    }

    /**
     * @param demandPlanCount 대상이 된 확정 수요계획 수
     * @param createdCount    생성된 일별 생산계획 행 수
     * @param workingDayCount 해당 월 가동일 수
     * @param totalQty        분배된 총 수량. 원래 총수요와 일치해야 한다
     */
    public record ExplosionResult(
            String yearMonth,
            int demandPlanCount,
            int createdCount,
            int workingDayCount,
            BigDecimal totalQty) {
    }
}
