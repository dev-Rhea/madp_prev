package com.madp.domain.production.application;

import com.madp.common.api.CalendarQueryPort;
import com.madp.common.api.DemandPlanQueryPort;
import com.madp.common.api.LineQueryPort;
import com.madp.common.api.calendar.WorkingCalendar;
import com.madp.common.api.dto.DemandPlanInfo;
import com.madp.common.api.dto.LineInfo;
import com.madp.common.event.ProductionPlanConfirmedEvent;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.common.web.response.PageResponse;
import com.madp.common.web.response.Warning;
import com.madp.domain.production.api.dto.ProductionPlanDtos.ProductionPlanCreateRequest;
import com.madp.domain.production.api.dto.ProductionPlanDtos.ProductionPlanResponse;
import com.madp.domain.production.api.dto.ProductionPlanDtos.ProductionPlanUpdateRequest;
import com.madp.domain.production.domain.entity.ProductionPlan;
import com.madp.domain.production.domain.repository.ProductionPlanQueryRepository;
import com.madp.domain.production.domain.repository.ProductionPlanRepository;
import com.madp.domain.production.domain.vo.CapacityWarning;
import com.madp.domain.production.domain.vo.ProductionPlanSearchCondition;
import com.madp.domain.production.infrastructure.outbox.ProductionEventPublisher;
import com.madp.domain.production.infrastructure.outbox.ProductionOutbox;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 생산계획 UseCase.
 *
 * <p><b>CAPA 초과는 거부하지 않고 경고한다.</b> 8월은 INFINITE 모드이므로 등록은 허용하고
 * {@code warnings[]}에 ERR_PP_014를 실어 보낸다. 자동 평준화를 하지 않기로 했으니
 * 시스템이 계획을 임의로 깎는 대신 계획자가 판단할 정보를 준다.
 *
 * <p><b>기존 계획까지 합산해 판정한다.</b> 같은 라인·날짜에 이미 400대가 잡혀 있는데
 * 200대를 더 넣으면, 신규 200대만 보고 "CAPA 500 이내"라고 판정하면 안 된다.
 *
 * <p><b>비가동일에는 계획을 세울 수 없다</b>(ERR_PP_015). 캘린더가 미등록이면 판정 자체가
 * 불가능하므로 ERR_PP_006으로 끊는다 — 기본값으로 넘겨짚지 않는다.
 */
@Service
@Transactional(readOnly = true)
public class ProductionPlanService {

    private final ProductionPlanRepository planRepository;
    private final ProductionPlanQueryRepository planQueryRepository;
    private final LineQueryPort lineQueryPort;
    private final CalendarQueryPort calendarQueryPort;
    private final DemandPlanQueryPort demandPlanQueryPort;
    private final ApplicationEventPublisher eventPublisher;
    private final ProductionOutbox outbox;
    private final ProductionEventPublisher snapshotPublisher;
    private final Clock clock;

    public ProductionPlanService(ProductionPlanRepository planRepository,
                                 ProductionPlanQueryRepository planQueryRepository,
                                 @MasterData LineQueryPort lineQueryPort,
                                 @MasterData CalendarQueryPort calendarQueryPort,
                                 DemandPlanQueryPort demandPlanQueryPort,
                                 ApplicationEventPublisher eventPublisher,
                                 ProductionOutbox outbox,
                                 ProductionEventPublisher snapshotPublisher,
                                 Clock clock) {
        this.planRepository = planRepository;
        this.planQueryRepository = planQueryRepository;
        this.lineQueryPort = lineQueryPort;
        this.calendarQueryPort = calendarQueryPort;
        this.demandPlanQueryPort = demandPlanQueryPort;
        this.eventPublisher = eventPublisher;
        this.outbox = outbox;
        this.snapshotPublisher = snapshotPublisher;
        this.clock = clock;
    }

    /**
     * 등록. CAPA 초과 시 경고를 함께 돌려준다.
     *
     * @throws BusinessException 비가동일(ERR_PP_015), 라인 없음(ERR_PP_003),
     *                           수요계획 미확정(ERR_PP_013)
     */
    @Transactional
    public Registered create(ProductionPlanCreateRequest request) {
        requireWorkingDay(request.plantId(), request.planDate());
        requireConfirmedDemandPlan(request.demandPlanId());

        ProductionPlan plan = ProductionPlan.create(
                request.plantId(), request.lineId(), request.itemId(), request.variantId(),
                request.demandPlanId(), request.planDate(), request.plannedQty());

        List<Warning> warnings = checkCapacity(
                request.lineId(), request.planDate(), request.plannedQty(), null);

        return new Registered(ProductionPlanResponse.from(planRepository.save(plan)), warnings);
    }

    /**
     * @throws BusinessException 없음(ERR_PP_010), 확정됨(ERR_PP_011)
     */
    @Transactional
    public Registered update(Long planId, ProductionPlanUpdateRequest request) {
        ProductionPlan plan = getOrThrow(planId);
        plan.update(request.lineId(), request.plannedQty());

        List<Warning> warnings = checkCapacity(
                request.lineId(), plan.getPlanDate(), request.plannedQty(), planId);

        return new Registered(ProductionPlanResponse.from(planRepository.save(plan)), warnings);
    }

    /**
     * @throws BusinessException 없음(ERR_PP_010), 확정됨(ERR_PP_011)
     */
    @Transactional
    public void delete(Long planId) {
        ProductionPlan plan = getOrThrow(planId);
        plan.requireDeletable();
        planRepository.delete(plan);
    }

    /**
     * 확정 → {@link ProductionPlanConfirmedEvent} 발행 → MRP 트리거.
     *
     * @throws BusinessException 없음(ERR_PP_010), 이미 확정됨(ERR_PP_012)
     */
    @Transactional
    public ProductionPlanResponse confirm(Long planId) {
        ProductionPlan plan = getOrThrow(planId);

        Instant now = Instant.now(clock);
        plan.confirm(now);
        // flush가 먼저다 — 버전이 여기서 올라가야 두 이벤트 모두 확정 후 버전을 싣는다
        ProductionPlan saved = planRepository.saveAndFlush(plan);

        // Read-Model 스냅샷을 확정 이벤트보다 먼저 낸다 (MSA ③). 둘 다 커밋 뒤 발행 순서대로
        // 전달되므로, scm이 Read-Model을 읽도록 켜져 있어도 MRP 트리거가 돌 때는 이 계획이
        // 이미 반영돼 있다
        snapshotPublisher.publish(ProductionSnapshots.plan(saved, now));

        ProductionPlanConfirmedEvent event = saved.confirmedEvent();
        // 아웃박스는 이 트랜잭션 안에서, 리스너 전달은 커밋 뒤에 — 둘 다 남긴다 (MSA ①)
        outbox.append(event);
        eventPublisher.publishEvent(event);

        return ProductionPlanResponse.from(saved);
    }

    public ProductionPlanResponse get(Long planId) {
        return ProductionPlanResponse.from(getOrThrow(planId));
    }

    public PageResponse<ProductionPlanResponse> search(
            ProductionPlanSearchCondition condition, int page, int size) {

        if (page < 0) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, "page must not be negative")
                    .onField("page");
        }
        if (size < 1 || size > 200) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, "size must be between 1 and 200")
                    .onField("size");
        }

        long offset = (long) page * size;
        List<ProductionPlanResponse> content =
                planQueryRepository.search(condition, offset, size).stream()
                        .map(ProductionPlanResponse::from)
                        .toList();
        return PageResponse.of(content, page, size, planQueryRepository.countBy(condition));
    }

    /**
     * CAPA 검증. 라인이 배정된 경우에만 동작한다.
     *
     * @param excludePlanId 수정 시 자기 자신을 합산에서 뺀다. 없으면 null
     * @return 초과하면 경고 한 건, 아니면 빈 목록
     */
    private List<Warning> checkCapacity(Long lineId, LocalDate planDate,
                                        BigDecimal plannedQty, Long excludePlanId) {
        if (lineId == null) {
            return List.of();
        }
        LineInfo line = lineQueryPort.findById(lineId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_PP_003).with("lineId", lineId));

        if (!line.hasCapacity()) {
            return List.of();
        }

        BigDecimal existing = planRepository.findByLineAndDate(lineId, planDate).stream()
                .filter(p -> excludePlanId == null || !excludePlanId.equals(p.getId()))
                .map(ProductionPlan::getPlannedQty)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal total = existing.add(plannedQty);
        if (!line.exceedsCapacity(total)) {
            return List.of();
        }

        CapacityWarning warning = new CapacityWarning(planDate, line.dailyCapacity(), total);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("lineId", lineId);
        detail.put("planDate", planDate.toString());
        detail.put("capacity", line.dailyCapacity());
        detail.put("planned", total);
        detail.put("excess", warning.excess());

        return List.of(Warning.of(CapacityWarning.CODE,
                ErrorCode.ERR_PP_014.defaultMessage(), detail));
    }

    /**
     * 계획일이 가동일인지.
     *
     * @throws BusinessException 비가동일(ERR_PP_015), 캘린더 미등록(ERR_PP_006)
     */
    private void requireWorkingDay(Long plantId, LocalDate planDate) {
        WorkingCalendar calendar = calendarQueryPort.load(plantId, planDate, planDate);
        if (!calendar.hasData(planDate)) {
            throw new BusinessException(ErrorCode.ERR_PP_006)
                    .onField("planDate")
                    .with("planDate", planDate.toString());
        }
        if (!calendar.isWorkingDay(planDate)) {
            throw new BusinessException(ErrorCode.ERR_PP_015)
                    .onField("planDate")
                    .with("planDate", planDate.toString());
        }
    }

    /**
     * 근거 수요계획이 확정 상태인지.
     *
     * <p>DRAFT 수요를 근거로 생산계획을 세우면, 수요가 바뀔 때 계획의 근거가 사라진다.
     *
     * @throws BusinessException 미확정 (ERR_PP_013)
     */
    private void requireConfirmedDemandPlan(Long demandPlanId) {
        if (demandPlanId == null) {
            return;
        }
        Optional<DemandPlanInfo> demandPlan = demandPlanQueryPort.findById(demandPlanId);
        if (demandPlan.isEmpty() || !demandPlan.get().confirmed()) {
            throw new BusinessException(ErrorCode.ERR_PP_013)
                    .onField("demandPlanId")
                    .with("demandPlanId", demandPlanId);
        }
    }

    private ProductionPlan getOrThrow(Long planId) {
        return planRepository.findById(planId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_PP_010)
                        .with("productionPlanId", planId));
    }

    /**
     * 등록·수정 결과. 경고를 함께 실어 컨트롤러가 {@code warnings[]}로 내보낸다.
     */
    public record Registered(ProductionPlanResponse plan, List<Warning> warnings) {
    }
}
