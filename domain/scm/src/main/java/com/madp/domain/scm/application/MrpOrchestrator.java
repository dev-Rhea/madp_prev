package com.madp.domain.scm.application;

import com.madp.common.api.BomQueryPort;
import com.madp.common.api.CalendarQueryPort;
import com.madp.common.api.ItemQueryPort;
import com.madp.common.api.ProductionPlanQueryPort;
import com.madp.common.api.calendar.WorkingDayCalculator;
import com.madp.common.api.dto.BomComponent;
import com.madp.common.api.dto.ItemInfo;
import com.madp.common.api.dto.ProductionPlanInfo;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.domain.scm.domain.entity.MrpPlan;
import com.madp.domain.scm.domain.entity.ScheduledReceipt;
import com.madp.domain.scm.domain.repository.InventoryRepository;
import com.madp.domain.scm.domain.repository.MrpPlanRepository;
import com.madp.domain.scm.domain.repository.ScheduledReceiptRepository;
import com.madp.domain.scm.domain.service.GrossRequirementCalculator;
import com.madp.domain.scm.domain.service.LeadTimeOffsetter;
import com.madp.domain.scm.domain.service.MrpEngine;
import com.madp.domain.scm.domain.service.MrpInput;
import com.madp.domain.scm.domain.service.MrpQuantityPolicy;
import com.madp.domain.scm.domain.service.NetRequirementCalculator;
import com.madp.domain.scm.domain.service.PlannedOrderQuantityCalculator;
import com.madp.domain.scm.domain.vo.MrpCalculation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * MRP 실행 오케스트레이션.
 *
 * <p><b>평범한 서비스 메서드다.</b> Spring Batch로 감싸기 전에 이 형태로 먼저 만든 이유는
 * 계획서 부록 A의 판단을 따른 것이다 — 배치 인프라 없이 계산 정확성만 집중 검증하고,
 * 나중에 Step은 이걸 청크 단위로 감싸기만 한다. 계산 로직이 Step 안에 들어가면
 * 배치를 띄우지 않고는 아무것도 확인할 수 없다.
 *
 * <p>이 클래스가 하는 일은 <b>조회와 조립</b>이다. 계산은 전부 {@link MrpEngine}과
 * 그 아래 도메인 서비스가 한다.
 *
 * <p><b>LLC를 먼저 정리한다.</b> BOM이 바뀐 뒤 재계산하지 않고 돌리면 낡은 레벨로
 * 처리 순서를 잡게 되고, 동일 자재의 소요가 얕은 레벨에서 확정되어 조용히 틀린다.
 */
@Service
@Transactional(readOnly = true)
public class MrpOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(MrpOrchestrator.class);

    private final ProductionPlanQueryPort productionPlanQueryPort;
    private final ItemQueryPort itemQueryPort;
    private final BomQueryPort bomQueryPort;
    private final CalendarQueryPort calendarQueryPort;
    private final InventoryRepository inventoryRepository;
    private final ScheduledReceiptRepository scheduledReceiptRepository;
    private final MrpPlanRepository mrpPlanRepository;
    private final MrpResultWriter resultWriter;
    private final LlcRecalculationService llcService;
    private final GrossRequirementCalculator grossCalculator;
    private final NetRequirementCalculator netCalculator;
    private final PlannedOrderQuantityCalculator orderQtyCalculator;
    private final MrpQuantityPolicy policy;
    private final Clock clock;

    public MrpOrchestrator(@UpstreamData ProductionPlanQueryPort productionPlanQueryPort,
                           @UpstreamData ItemQueryPort itemQueryPort,
                           @UpstreamData BomQueryPort bomQueryPort,
                           @UpstreamData CalendarQueryPort calendarQueryPort,
                           InventoryRepository inventoryRepository,
                           ScheduledReceiptRepository scheduledReceiptRepository,
                           MrpPlanRepository mrpPlanRepository,
                           MrpResultWriter resultWriter,
                           LlcRecalculationService llcService,
                           GrossRequirementCalculator grossCalculator,
                           NetRequirementCalculator netCalculator,
                           PlannedOrderQuantityCalculator orderQtyCalculator,
                           MrpQuantityPolicy policy,
                           Clock clock) {
        this.productionPlanQueryPort = productionPlanQueryPort;
        this.itemQueryPort = itemQueryPort;
        this.bomQueryPort = bomQueryPort;
        this.calendarQueryPort = calendarQueryPort;
        this.inventoryRepository = inventoryRepository;
        this.scheduledReceiptRepository = scheduledReceiptRepository;
        this.mrpPlanRepository = mrpPlanRepository;
        this.resultWriter = resultWriter;
        this.llcService = llcService;
        this.grossCalculator = grossCalculator;
        this.netCalculator = netCalculator;
        this.orderQtyCalculator = orderQtyCalculator;
        this.policy = policy;
        this.clock = clock;
    }
    /**
     * MRP 실행 후 결과를 저장한다.
     *
     * <p><b>회차 헤더를 계산 전에 저장한다.</b> 결과 행이 {@code mrp_plan_id}를 필요로 하고,
     * 도중에 죽었을 때 RUNNING으로 남은 행이 있어야 무엇이 실패했는지 알 수 있다.
     *
     * @throws BusinessException 생산계획 없음(ERR_SC_060), 미확정(ERR_SC_061),
     *                           조회 기간 오류(ERR_SC_066)
     */
    @Transactional
    public MrpRunResult run(MrpRunCommand command) {
        validate(command);

        ProductionPlanInfo anchor = productionPlanQueryPort.findById(command.productionPlanId())
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_SC_060)
                        .with("productionPlanId", command.productionPlanId()));
        if (!anchor.confirmed()) {
            throw new BusinessException(ErrorCode.ERR_SC_061)
                    .with("productionPlanId", command.productionPlanId());
        }

        // BOM이 바뀐 뒤라면 여기서 정리한다. 낡은 LLC로 돌리면 처리 순서가 틀어진다
        if (llcService.needsRecalculation()) {
            log.info("LLC is stale — recalculating before MRP");
            llcService.recalculate();
        }

        MrpPlan plan = resolvePlan(command);

        // 실패한 회차를 FAILED로 닫는 것은 여기가 아니라 MrpPlanClosingListener다.
        // 여기서 잡아 저장하고 다시 던지면 그 저장까지 이 트랜잭션과 함께 롤백된다
        return execute(plan, anchor, command);
    }

    /**
     * 이 회차의 헤더를 확보한다.
     *
     * <p><b>회차 ID를 미리 받는 경로가 있는 이유는 배치 때문이다.</b> 비동기 실행은 202와
     * 함께 회차 ID를 돌려줘야 하므로 헤더가 Job 시작 전에 존재해야 하고, 그 ID가
     * JobParameter가 되면 재시작 시 같은 회차로 돌아온다.
     *
     * <p>재시작이면 <b>그 회차의 결과 행을 먼저 지운다.</b> 중단된 실행이 남긴 절반짜리
     * 결과 위에 다시 쓰면 같은 소요가 두 번 잡힌다. 지우는 범위는 이 회차뿐이며
     * 과거 회차는 건드리지 않는다 — 회차 비교가 그것으로 성립한다.
     */
    private MrpPlan resolvePlan(MrpRunCommand command) {
        if (command.mrpPlanId() == null) {
            return mrpPlanRepository.save(MrpPlan.start(
                    command.productionPlanId(), command.targetFrom(), command.targetTo(),
                    Instant.now(clock)));
        }
        MrpPlan existing = mrpPlanRepository.findById(command.mrpPlanId())
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_SC_068)
                        .with("mrpPlanId", command.mrpPlanId()));

        int purged = resultWriter.purge(existing.getId());
        if (purged > 0) {
            log.warn("restart detected — purged {} rows of mrp plan {}",
                    purged, existing.getId());
        }
        existing.reopen(Instant.now(clock));
        return mrpPlanRepository.save(existing);
    }

    private MrpRunResult execute(MrpPlan plan, ProductionPlanInfo anchor,
                                 MrpRunCommand command) {

        List<ProductionPlanInfo> demands = productionPlanQueryPort.findConfirmedBetween(
                anchor.plantId(), command.targetFrom(), command.targetTo());

        LocalDate today = LocalDate.now(clock);
        if (demands.isEmpty()) {
            // 계산할 것이 없는 것은 실패가 아니다. 빈 회차로 정상 종료한다
            log.warn("no confirmed production plan in {} ~ {}",
                    command.targetFrom(), command.targetTo());
            plan.complete(0, false, Instant.now(clock));
            mrpPlanRepository.save(plan);
            return new MrpRunResult(plan.getId(), new MrpCalculation(List.of(), List.of(), 0),
                    new MrpResultWriter.WriteSummary(0, 0, 0));
        }

        MrpInput input = assemble(demands);
        MrpEngine engine = new MrpEngine(grossCalculator, netCalculator, orderQtyCalculator,
                leadTimeOffsetter(anchor.plantId(), command, input), policy);

        MrpCalculation calculation = engine.run(input, today);
        MrpResultWriter.WriteSummary summary =
                resultWriter.write(plan.getId(), calculation, today);

        plan.complete(summary.exceptionCount(), calculation.hasError(), Instant.now(clock));
        mrpPlanRepository.save(plan);

        log.info("MRP done: planId={}, plans={}, results={}, pegging={}, exceptions={}, "
                        + "orders={}, maxLevel={}, status={}",
                plan.getId(), demands.size(), summary.resultCount(), summary.peggingCount(),
                summary.exceptionCount(), calculation.orderCount(), calculation.maxLevel(),
                plan.getStatus());

        return new MrpRunResult(plan.getId(), calculation, summary);
    }

    /**
     * 계산에 필요한 데이터를 모은다.
     *
     * <p><b>모든 조회가 건수와 무관하게 고정 횟수다.</b> 품목 수에 비례해 쿼리가 늘면
     * 10만 품목 규모에서 그 비용이 계산 자체를 압도한다.
     *
     * <pre>
     *   BOM 구성    1회
     *   LLC         1회
     *   품목         1회
     *   재고         1회  ← 품목마다 조회하던 것을 집계 한 방으로
     *   입고예정      1회  ← 위와 같음
     * </pre>
     *
     * <p>재고와 입고예정은 품목 ID로 거르지 않고 <b>통째로 읽어 메모리에서 나눈다.</b>
     * 품목 ID 10만 개를 IN 절에 넣는 것은 대안이 아니다 — 파싱과 플랜 수립이 조회보다
     * 오래 걸린다. 입고예정만 날짜로 자르는데, 소요 구간 밖의 도착분은 어차피
     * 차감 대상이 아니기 때문이다.
     */
    private MrpInput assemble(List<ProductionPlanInfo> demands) {
        MrpInput.Builder builder = MrpInput.builder();

        for (ProductionPlanInfo plan : demands) {
            builder.addTopLevelDemand(plan.itemId(), plan.planDate(), plan.plannedQty(),
                    plan.productionPlanId());
        }

        List<BomComponent> components = bomQueryPort.findAllComponents();
        builder.components(components);

        Map<Long, Integer> levels = llcService.currentLevels();
        builder.levels(levels);

        List<ItemInfo> items = itemQueryPort.findAllByIds(relevantItemIds(demands, components));
        builder.items(items);

        inventoryRepository.sumAvailableByItem().forEach(builder::onHand);

        // 소요일 당일 도착은 늦으므로, 마지막 소요일까지 도착하는 것만 있으면 된다
        LocalDate lastRequireDate = demands.stream()
                .map(ProductionPlanInfo::planDate)
                .max(LocalDate::compareTo)
                .orElseThrow();

        for (ScheduledReceipt receipt : scheduledReceiptRepository
                .findAllArrivingBefore(lastRequireDate)) {
            builder.scheduledReceipt(
                    receipt.getItemId(), receipt.getExpectedDate(), receipt.getQty());
        }
        return builder.build();
    }

    /** 최상위 수요 품목 + BOM에 등장하는 모든 품목. */
    private List<Long> relevantItemIds(List<ProductionPlanInfo> demands,
                                       List<BomComponent> components) {
        Set<Long> ids = new HashSet<>();
        demands.forEach(plan -> ids.add(plan.itemId()));
        for (BomComponent component : components) {
            ids.add(component.parentItemId());
            ids.add(component.childItemId());
        }
        return new ArrayList<>(ids);
    }

    /**
     * Plant의 캘린더를 적재해 리드타임 역산기를 만든다.
     *
     * <p>구간을 넉넉히 잡는다 — 리드타임이 30일을 넘는 품목이 있고, 다단계로 내려가면
     * 발주일이 소요일보다 훨씬 앞선다. 구간이 짧으면 역산 도중 미등록 구간을 만나
     * ERR_PP_006으로 끊긴다.
     *
     * <p><b>얼마나 넉넉해야 하는지는 데이터가 정한다.</b> 설정값({@code calendarLookbackDays},
     * 기본 180일)과 {@link LeadTimeOffsetter#requiredLookbackDays} 중 큰 쪽을 쓴다.
     */
    private LeadTimeOffsetter leadTimeOffsetter(long plantId, MrpRunCommand command,
                                                MrpInput input) {
        int lookback = Math.max(command.calendarLookbackDays(),
                LeadTimeOffsetter.requiredLookbackDays(input.maxLevel(), input.maxLeadTimeDays()));
        LocalDate from = command.targetFrom().minusDays(lookback);
        LocalDate to = command.targetTo().plusDays(30);

        return new LeadTimeOffsetter(
                new WorkingDayCalculator(calendarQueryPort.load(plantId, from, to)));
    }

    private void validate(MrpRunCommand command) {
        if (command.targetFrom().isAfter(command.targetTo())) {
            throw new BusinessException(ErrorCode.ERR_SC_066)
                    .with("targetFrom", command.targetFrom().toString())
                    .with("targetTo", command.targetTo().toString());
        }
    }

    /**
     * @param calendarLookbackDays 캘린더를 소요 구간보다 얼마나 앞에서부터 적재할지.
     *                             다단계 리드타임 역산이 이 범위를 넘으면 ERR_PP_006이 난다
     * @param mrpPlanId            이미 만들어 둔 회차 헤더. null이면 새로 만든다.
     *                             배치는 202 응답에 회차 ID를 실어야 하므로 미리 만든다
     */
    public record MrpRunCommand(
            long productionPlanId,
            LocalDate targetFrom,
            LocalDate targetTo,
            int calendarLookbackDays,
            Long mrpPlanId) {

        public MrpRunCommand(long productionPlanId, LocalDate targetFrom, LocalDate targetTo) {
            this(productionPlanId, targetFrom, targetTo, 180, null);
        }

        /** 배치 경로 — 헤더를 미리 만들어 두고 그 ID로 실행한다. */
        public MrpRunCommand withPlan(Long mrpPlanId) {
            return new MrpRunCommand(productionPlanId, targetFrom, targetTo,
                    calendarLookbackDays, mrpPlanId);
        }
    }

    /**
     * 실행 결과.
     *
     * <p>계산 결과를 그대로 돌려주는 이유는 <b>테스트가 저장을 거치지 않고 검증할 수 있어야</b>
     * 하기 때문이다. 조회 API는 {@code mrpPlanId}로 다시 읽는다.
     */
    public record MrpRunResult(
            Long mrpPlanId,
            MrpCalculation calculation,
            MrpResultWriter.WriteSummary summary) {
    }
}
