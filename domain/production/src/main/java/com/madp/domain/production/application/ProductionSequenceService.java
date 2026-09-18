package com.madp.domain.production.application;

import com.madp.common.api.ItemQueryPort;
import com.madp.common.api.dto.ItemInfo;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.domain.production.domain.entity.ProductionOrder;
import com.madp.domain.production.domain.entity.ProductionPlan;
import com.madp.domain.production.domain.entity.ProductionPlanStatus;
import com.madp.domain.production.domain.repository.ProductionOrderRepository;
import com.madp.domain.production.domain.repository.ProductionPlanQueryRepository;
import com.madp.domain.production.domain.service.ProductionSequencer;
import com.madp.domain.production.domain.service.SequenceNumbering;
import com.madp.domain.production.domain.vo.ProductionPlanSearchCondition;
import com.madp.domain.production.domain.vo.SequenceCandidate;
import com.madp.domain.production.domain.vo.SequenceResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 확정 생산계획 → 생산순서 생성.
 *
 * <h2>라인별로 따로 세운다</h2>
 * 순번은 라인·일자 안에서만 의미가 있다. 서로 다른 라인의 오더를 한 줄로 세우면
 * 순번이 뭘 뜻하는지 알 수 없고, <b>셋업 전환도 라인 안에서만 일어난다</b> — A라인의
 * 빨강 다음에 B라인의 파랑이 온다고 해서 색을 바꾸지 않는다.
 *
 * <h2>재생성은 지우고 다시 쓴다</h2>
 * 같은 라인·일자를 다시 세우면 기존 오더를 지운다. 덧쓰면 순번이 겹치고, 무엇을
 * 만들어야 하는지 알 수 없는 목록이 남는다.
 *
 * <p>단, <b>진행 중이거나 끝난 오더가 있으면 거부한다.</b> 이미 라인에 올라간 것을
 * 지우는 것은 계획 조정이 아니라 사실의 삭제다.
 */
@Service
public class ProductionSequenceService {

    private static final Logger log =
            LoggerFactory.getLogger(ProductionSequenceService.class);

    private final ProductionPlanQueryRepository planQueryRepository;
    private final ProductionOrderRepository orderRepository;
    private final ItemQueryPort itemQueryPort;
    private final ProductionSequencer sequencer;

    public ProductionSequenceService(ProductionPlanQueryRepository planQueryRepository,
                                     ProductionOrderRepository orderRepository,
                                     @MasterData ItemQueryPort itemQueryPort,
                                     ProductionSequencer sequencer) {
        this.planQueryRepository = planQueryRepository;
        this.orderRepository = orderRepository;
        this.itemQueryPort = itemQueryPort;
        this.sequencer = sequencer;
    }

    /**
     * 지정 공장·일자의 생산순서를 만든다.
     *
     * <p>대상은 <b>납기가 그 날짜 이하인</b> 확정 계획이다 — 지난 날짜의 미처리 계획은
     * 지연분이고, EDD 정렬이 그것을 맨 앞에 놓는다.
     *
     * @return 라인별 결과. 셋업 전환 감소를 담고 있어 그대로 응답에 실을 수 있다
     */
    @Transactional
    @CacheEvict(cacheNames = "production:orders", allEntries = true)
    public GenerateReport generate(long plantId, LocalDate planDate) {
        List<ProductionPlan> plans = planQueryRepository.search(
                new ProductionPlanSearchCondition(
                        plantId, null, null, planDate, ProductionPlanStatus.CONFIRMED),
                0, Integer.MAX_VALUE);

        if (plans.isEmpty()) {
            log.warn("no confirmed production plan for plant {} up to {}", plantId, planDate);
            return GenerateReport.empty(plantId, planDate);
        }

        Map<Long, ItemInfo> items = loadItems(plans);
        Map<Long, List<ProductionPlan>> byLine = groupByLine(plans);

        List<LineReport> lineReports = new ArrayList<>(byLine.size());
        List<ProductionOrder> allOrders = new ArrayList<>();

        for (Map.Entry<Long, List<ProductionPlan>> entry : byLine.entrySet()) {
            long lineId = entry.getKey();
            replaceExisting(lineId, planDate);

            SequenceResult result = sequencer.sequence(
                    toCandidates(entry.getValue(), items), planDate);

            allOrders.addAll(toOrders(result, plantId, lineId, planDate));
            lineReports.add(LineReport.from(lineId, result));
        }

        orderRepository.saveAll(allOrders);

        log.info("sequenced {} orders across {} lines for plant {} on {}",
                allOrders.size(), lineReports.size(), plantId, planDate);

        return new GenerateReport(plantId, planDate, allOrders.size(), lineReports);
    }

    /**
     * 라인이 지정되지 않은 계획은 순서를 세울 수 없다.
     *
     * <p>어느 라인에서 만들지 정해지지 않았는데 순번을 붙이면 그 숫자가 무엇을
     * 뜻하는지 아무도 모른다. 조용히 건너뛰지 않고 남겨 두 계획자가 라인을 지정하게 한다.
     */
    private Map<Long, List<ProductionPlan>> groupByLine(List<ProductionPlan> plans) {
        Map<Long, List<ProductionPlan>> byLine = new LinkedHashMap<>();
        int unassigned = 0;

        for (ProductionPlan plan : plans) {
            if (plan.getLineId() == null) {
                unassigned++;
                continue;
            }
            byLine.computeIfAbsent(plan.getLineId(), key -> new ArrayList<>()).add(plan);
        }
        if (unassigned > 0) {
            log.warn("{} confirmed plans have no line and were not sequenced", unassigned);
        }
        return byLine;
    }

    /**
     * 기존 오더를 지운다.
     *
     * @throws BusinessException 진행 중이거나 끝난 오더가 있음 (ERR_PP_022)
     */
    private void replaceExisting(long lineId, LocalDate planDate) {
        List<ProductionOrder> existing = orderRepository.findByLineAndDate(lineId, planDate);
        if (existing.isEmpty()) {
            return;
        }
        boolean started = existing.stream()
                .anyMatch(order -> !order.getStatus().isResequenceable());

        if (started) {
            throw new BusinessException(ErrorCode.ERR_PP_022)
                    .with("lineId", lineId)
                    .with("planDate", planDate.toString())
                    .with("reason", "orders already started on this line");
        }
        int removed = orderRepository.deleteByLineAndDate(lineId, planDate);
        log.info("replaced {} existing orders on line {} for {}", removed, lineId, planDate);
    }

    /** 품목을 한 번에 읽는다. 계획마다 조회하면 그것이 곧 N+1이다. */
    private Map<Long, ItemInfo> loadItems(List<ProductionPlan> plans) {
        List<Long> itemIds = plans.stream()
                .map(ProductionPlan::getItemId)
                .distinct()
                .toList();

        return itemQueryPort.findAllByIds(itemIds).stream()
                .collect(Collectors.toMap(ItemInfo::itemId, Function.identity(),
                        (first, second) -> first));
    }

    /**
     * 셋업 그룹은 품목 마스터에서 온다.
     *
     * <p>품목을 찾지 못하면 그룹을 {@code null}로 둔다 — 임의의 값을 넣으면 서로
     * 무관한 품목이 같은 셋업으로 묶여 전환 횟수가 실제보다 적게 보고된다.
     */
    private List<SequenceCandidate> toCandidates(List<ProductionPlan> plans,
                                                 Map<Long, ItemInfo> items) {
        return plans.stream()
                .map(plan -> {
                    ItemInfo item = items.get(plan.getItemId());
                    return new SequenceCandidate(
                            plan.getId(), plan.getItemId(), plan.getVariantId(),
                            plan.getPlannedQty(), plan.getPlanDate(),
                            item == null ? null : item.setupGroup(),
                            null);
                })
                .toList();
    }

    private List<ProductionOrder> toOrders(SequenceResult result, long plantId, long lineId,
                                           LocalDate planDate) {
        List<ProductionOrder> orders = new ArrayList<>(result.size());
        for (int index = 0; index < result.ordered().size(); index++) {
            orders.add(ProductionOrder.of(
                    result.ordered().get(index), plantId, lineId, planDate,
                    SequenceNumbering.initial(index)));
        }
        return orders;
    }

    /**
     * 라인 하나의 결과.
     *
     * @param setupChanges         적용된 순서의 셋업 전환 횟수
     * @param baselineSetupChanges 그룹핑 없이 EDD만 적용했을 때. <b>기준선이 없으면
     *                             "줄였다"는 주장에 근거가 없다</b>
     */
    public record LineReport(
            long lineId,
            int orderCount,
            int setupChanges,
            int baselineSetupChanges,
            int reductionPercent,
            int pulledForward) {

        static LineReport from(long lineId, SequenceResult result) {
            return new LineReport(lineId, result.size(), result.setupChanges(),
                    result.baselineSetupChanges(), result.reductionPercent(),
                    result.pulledForward());
        }
    }

    /** 실행 결과 요약. 수동 실행 API가 그대로 돌려준다. */
    public record GenerateReport(
            long plantId,
            LocalDate planDate,
            int orderCount,
            List<LineReport> lines) {

        static GenerateReport empty(long plantId, LocalDate planDate) {
            return new GenerateReport(plantId, planDate, 0, List.of());
        }

        public int totalSetupChangesAvoided() {
            return lines.stream()
                    .mapToInt(line -> line.baselineSetupChanges() - line.setupChanges())
                    .sum();
        }
    }
}
