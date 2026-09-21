package com.madp.domain.demand.application;

import com.madp.common.api.ItemQueryPort;
import com.madp.common.event.DemandPlanConfirmedEvent;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.common.web.response.PageResponse;
import com.madp.domain.demand.api.dto.DemandPlanDtos.DemandPlanCreateRequest;
import com.madp.domain.demand.api.dto.DemandPlanDtos.DemandPlanResponse;
import com.madp.domain.demand.api.dto.DemandPlanDtos.DemandPlanUpdateRequest;
import com.madp.domain.demand.domain.entity.DemandPlan;
import com.madp.domain.demand.domain.repository.DemandPlanQueryRepository;
import com.madp.domain.demand.domain.repository.DemandPlanRepository;
import com.madp.domain.demand.domain.vo.DemandPlanSearchCondition;
import com.madp.domain.demand.infrastructure.outbox.DemandOutbox;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;

/**
 * 수요계획 UseCase.
 *
 * <p><b>이벤트는 발행만 하고 후속 처리를 기다리지 않는다.</b> 확정 이벤트를 받는 쪽은
 * {@code @TransactionalEventListener(AFTER_COMMIT)}로 커밋 이후에 동작한다. 트랜잭션
 * 안에서 처리하면 수요계획 저장이 롤백돼도 후속 작업은 이미 일어난 상태가 된다.
 * 9월에 Kafka로 옮길 때도 이 경계가 그대로 Outbox 발행 지점이 된다.
 *
 * <p><b>품목 존재 확인은 {@link ItemQueryPort}를 거친다.</b> demand가 master를 직접
 * 참조하면 ArchUnit에 걸리고 9월 분리 시 순환 의존이 된다.
 *
 * <p><b>{@link Clock}을 주입받는다.</b> "과거 연월인가" 판정과 확정 시각이 실제 시각에
 * 의존하면 테스트가 달이 바뀔 때마다 깨진다.
 */
@Service
@Transactional(readOnly = true)
public class DemandPlanService {

    private final DemandPlanRepository demandPlanRepository;
    private final DemandPlanQueryRepository demandPlanQueryRepository;
    private final ItemQueryPort itemQueryPort;
    private final ApplicationEventPublisher eventPublisher;
    private final DemandOutbox outbox;
    private final Clock clock;

    public DemandPlanService(DemandPlanRepository demandPlanRepository,
                             DemandPlanQueryRepository demandPlanQueryRepository,
                             @MasterData ItemQueryPort itemQueryPort,
                             ApplicationEventPublisher eventPublisher,
                             DemandOutbox outbox,
                             Clock clock) {
        this.demandPlanRepository = demandPlanRepository;
        this.demandPlanQueryRepository = demandPlanQueryRepository;
        this.itemQueryPort = itemQueryPort;
        this.eventPublisher = eventPublisher;
        this.outbox = outbox;
        this.clock = clock;
    }

    /**
     * @throws BusinessException 중복(ERR_DM_001), 품목 없음(ERR_SC_001),
     *                           수량 오류(ERR_DM_007), 과거 연월(ERR_DM_009)
     */
    @Transactional
    public DemandPlanResponse create(DemandPlanCreateRequest request) {
        YearMonth yearMonth = request.yearMonth();

        if (demandPlanRepository.existsByUniqueKey(
                request.salesChannelId(), request.itemId(), request.variantId(), yearMonth)) {
            throw new BusinessException(ErrorCode.ERR_DM_001)
                    .with("salesChannelId", request.salesChannelId())
                    .with("itemId", request.itemId())
                    .with("variantId", request.variantId())
                    .with("yearMonth", yearMonth.toString());
        }
        requireItem(request.itemId());

        DemandPlan plan = DemandPlan.create(
                request.salesChannelId(), request.itemId(), request.variantId(),
                yearMonth, request.targetQty(), YearMonth.now(clock));

        return DemandPlanResponse.from(demandPlanRepository.save(plan));
    }

    /**
     * 목표 수량 수정. DRAFT만 가능하다.
     *
     * @throws BusinessException 없음(ERR_DM_002), 확정됨(ERR_DM_003), 수량 오류(ERR_DM_007)
     */
    @Transactional
    public DemandPlanResponse update(Long demandPlanId, DemandPlanUpdateRequest request) {
        DemandPlan plan = getOrThrow(demandPlanId);
        plan.changeTargetQty(request.targetQty());
        return DemandPlanResponse.from(demandPlanRepository.save(plan));
    }

    /**
     * 물리 삭제. DRAFT만 가능하다.
     *
     * <p>품목과 달리 <b>논리 삭제를 쓰지 않는다.</b> 확정 전 계획은 아직 아무것도 참조하지
     * 않으므로 남겨둘 이유가 없고, UNIQUE 키를 점유한 채 남으면 같은 조건으로 다시
     * 등록할 수 없게 된다.
     *
     * @throws BusinessException 없음(ERR_DM_002), 확정됨(ERR_DM_004)
     */
    @Transactional
    public void delete(Long demandPlanId) {
        DemandPlan plan = getOrThrow(demandPlanId);
        plan.requireDeletable();
        demandPlanRepository.delete(plan);
    }

    /**
     * 확정 → {@link DemandPlanConfirmedEvent} 발행.
     *
     * @throws BusinessException 없음(ERR_DM_002), 이미 확정됨(ERR_DM_005)
     */
    @Transactional
    public DemandPlanResponse confirm(Long demandPlanId) {
        DemandPlan plan = getOrThrow(demandPlanId);

        DemandPlanConfirmedEvent event = plan.confirm(Instant.now(clock));
        demandPlanRepository.save(plan);
        // 아웃박스는 이 트랜잭션 안에서, 리스너 전달은 커밋 뒤에 — 둘 다 남긴다 (MSA ①)
        outbox.append(event);
        eventPublisher.publishEvent(event);

        return DemandPlanResponse.from(plan);
    }

    public DemandPlanResponse get(Long demandPlanId) {
        return DemandPlanResponse.from(getOrThrow(demandPlanId));
    }

    public PageResponse<DemandPlanResponse> search(
            DemandPlanSearchCondition condition, int page, int size) {

        if (page < 0) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, "page must not be negative")
                    .onField("page");
        }
        if (size < 1 || size > 200) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, "size must be between 1 and 200")
                    .onField("size");
        }

        long offset = (long) page * size;
        List<DemandPlanResponse> content =
                demandPlanQueryRepository.search(condition, offset, size).stream()
                        .map(DemandPlanResponse::from)
                        .toList();
        long total = demandPlanQueryRepository.countBy(condition);

        return PageResponse.of(content, page, size, total);
    }

    private void requireItem(Long itemId) {
        if (!itemQueryPort.exists(itemId)) {
            throw new BusinessException(ErrorCode.ERR_SC_001).with("itemId", itemId);
        }
    }

    private DemandPlan getOrThrow(Long demandPlanId) {
        return demandPlanRepository.findById(demandPlanId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_DM_002)
                        .with("demandPlanId", demandPlanId));
    }
}
