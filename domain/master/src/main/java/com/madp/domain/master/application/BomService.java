package com.madp.domain.master.application;

import com.madp.common.event.BomChangedEvent;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.domain.master.api.dto.BomComponentRequest;
import com.madp.domain.master.api.dto.BomRegisterRequest;
import com.madp.domain.master.domain.entity.Bom;
import com.madp.domain.master.domain.entity.Item;
import com.madp.domain.master.domain.repository.BomRepository;
import com.madp.domain.master.domain.repository.ItemRepository;
import com.madp.domain.master.domain.service.BomCycleException;
import com.madp.domain.master.domain.service.BomCycleValidator;
import com.madp.domain.master.domain.service.BomDepthExceededException;
import com.madp.domain.master.domain.service.BomEdgeProvider;
import com.madp.domain.master.infrastructure.outbox.MasterEventPublisher;
import com.madp.domain.master.infrastructure.outbox.MasterOutbox;
import com.madp.domain.master.infrastructure.persistence.MasterSnapshotQuery;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * BOM 등록. <b>준비 기간에 만든 {@link BomCycleValidator}가 여기서 실제 데이터에 연결된다.</b>
 *
 * <p>검증 순서가 중요하다. 싼 검사부터 하고 DB를 훑는 검사를 마지막에 둔다.
 * <ol>
 *   <li>요청 내부 중복 (메모리) — ERR_SC_025</li>
 *   <li>상위 품목 존재·유형 (조회 1회) — ERR_SC_001 / ERR_SC_022</li>
 *   <li>하위 품목 존재 (조회 1회) — ERR_SC_001</li>
 *   <li>기존 등록 중복 — ERR_SC_025</li>
 *   <li>순환 참조 (그래프 탐색) — ERR_SC_020</li>
 * </ol>
 * 순환 검증이 가장 비싸므로 맨 뒤다. 앞에서 걸릴 요청이 굳이 그래프를 훑을 이유가 없다.
 *
 * <p><b>구성품을 한 건씩 순환 검증한다.</b> 요청의 구성품들은 모두 같은 부모를 갖지만,
 * 각 하위 품목이 부모에 도달하는 경로는 서로 다르다. 하나로 묶어 검사할 수 없다.
 */
@Service
@Transactional(readOnly = true)
public class BomService {

    private final BomRepository bomRepository;
    private final ItemRepository itemRepository;
    private final BomCycleValidator cycleValidator;
    private final ApplicationEventPublisher eventPublisher;
    private final MasterOutbox outbox;
    private final MasterEventPublisher snapshotPublisher;
    private final MasterSnapshotQuery snapshotQuery;
    private final Clock clock;

    public BomService(BomRepository bomRepository,
                      ItemRepository itemRepository,
                      BomCycleValidator cycleValidator,
                      ApplicationEventPublisher eventPublisher,
                      MasterOutbox outbox,
                      MasterEventPublisher snapshotPublisher,
                      MasterSnapshotQuery snapshotQuery,
                      Clock clock) {
        this.bomRepository = bomRepository;
        this.itemRepository = itemRepository;
        this.cycleValidator = cycleValidator;
        this.eventPublisher = eventPublisher;
        this.outbox = outbox;
        this.snapshotPublisher = snapshotPublisher;
        this.snapshotQuery = snapshotQuery;
        this.clock = clock;
    }

    /**
     * BOM 등록. 구성품 전체가 통과해야 하나라도 저장된다.
     *
     * @throws BusinessException 위 검증 목록 중 하나
     */
    @Transactional
    public int register(BomRegisterRequest request) {
        long parentItemId = request.parentItemId();
        List<BomComponentRequest> components = request.components();

        if (components == null || components.isEmpty()) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, "components must not be empty")
                    .onField("components");
        }

        rejectDuplicatesInRequest(components);
        Item parent = requireItem(parentItemId);
        rejectRawMaterialParent(parent);

        BomEdgeProvider edges = bomRepository::findChildItemIds;
        LocalDate today = LocalDate.now(clock);

        List<Bom> toSave = new ArrayList<>(components.size());
        List<Long> childItemIds = new ArrayList<>(components.size());
        for (BomComponentRequest component : components) {
            requireItem(component.childItemId());
            rejectAlreadyRegistered(parentItemId, component.childItemId());
            validateNoCycle(parentItemId, component.childItemId(), edges);

            toSave.add(Bom.create(
                    parentItemId,
                    component.childItemId(),
                    component.qtyPerUnit(),
                    component.unit(),
                    component.scrapRate(),
                    component.seq(),
                    today));
            childItemIds.add(component.childItemId());
        }
        int saved = bomRepository.saveAll(toSave).size();

        // Low-Level Code가 낡았다는 신호. 받는 쪽은 is_dirty만 세우고 계산은 배치가 한다 —
        // 등록 한 건마다 50만 간선을 다시 훑으면 이 API가 감당하지 못한다.
        BomChangedEvent event =
                BomChangedEvent.registered(parentItemId, childItemIds, Instant.now(clock));
        // 아웃박스는 이 트랜잭션 안에서, 리스너 전달은 커밋 뒤에 — 둘 다 남긴다 (MSA ①)
        outbox.append(event);
        eventPublisher.publishEvent(event);

        // Read-Model용 스냅샷 (MSA ③). 이번 요청분이 아니라 이 상위의 활성 구성품 전체다 —
        // 등록은 기존 구성품에 덧붙이므로 요청만 실으면 소비자가 기존 행을 지워버린다.
        // 조회가 flush를 일으켜 방금 저장한 행까지 읽힌다
        snapshotPublisher.publish(MasterSnapshots.bom(parentItemId,
                snapshotQuery.activeComponents(List.of(parentItemId)).get(parentItemId),
                Instant.now(clock)));

        return saved;
    }

    /**
     * 순환참조 검증만 수행한다 — {@code POST /boms/{itemId}/validate}.
     *
     * <p>등록 전에 미리 확인하거나, 이미 저장된 데이터를 점검할 때 쓴다.
     *
     * @return 문제가 없으면 true
     */
    public boolean validateNoCycle(long itemId) {
        BomEdgeProvider edges = bomRepository::findChildItemIds;
        for (Long childItemId : bomRepository.findChildItemIds(itemId)) {
            validateNoCycle(itemId, childItemId, edges);
        }
        return true;
    }

    /**
     * 순환 검증기의 도메인 예외를 HTTP 응답용 예외로 옮긴다.
     *
     * <p>도메인 서비스는 common-web을 모르므로 문자열 코드만 들고 있다. 변환은 여기 몫이다.
     * 순환 경로를 {@code detail.cyclePath}에 실어 어느 경로가 문제인지 바로 보이게 한다.
     */
    private void validateNoCycle(long parentItemId, long childItemId, BomEdgeProvider edges) {
        try {
            cycleValidator.validate(parentItemId, childItemId, edges);
        } catch (BomCycleException e) {
            throw new BusinessException(ErrorCode.from(e.errorCode()))
                    .onField("components")
                    .with("cyclePath", e.cyclePath());
        } catch (BomDepthExceededException e) {
            throw new BusinessException(ErrorCode.from(e.errorCode()))
                    .onField("components")
                    .with("maxDepth", e.maxDepth())
                    .with("itemId", e.itemIdAtLimit());
        }
    }

    /** 같은 요청 안에 동일 하위 품목이 두 번 오면 UNIQUE 제약에 걸리기 전에 잡는다. */
    private void rejectDuplicatesInRequest(List<BomComponentRequest> components) {
        Set<Long> seen = new HashSet<>();
        for (BomComponentRequest component : components) {
            if (!seen.add(component.childItemId())) {
                throw new BusinessException(ErrorCode.ERR_SC_025)
                        .onField("components")
                        .with("childItemId", component.childItemId());
            }
        }
    }

    private void rejectAlreadyRegistered(long parentItemId, long childItemId) {
        if (bomRepository.existsByParentAndChild(parentItemId, childItemId)) {
            throw new BusinessException(ErrorCode.ERR_SC_025)
                    .onField("components")
                    .with("childItemId", childItemId);
        }
    }

    /** 원자재는 상위 품목이 될 수 없다. */
    private void rejectRawMaterialParent(Item parent) {
        if (!parent.canHaveComponents()) {
            throw new BusinessException(ErrorCode.ERR_SC_022)
                    .onField("parentItemId")
                    .with("itemType", parent.getItemType().name());
        }
    }

    private Item requireItem(long itemId) {
        return itemRepository.findById(itemId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_SC_001)
                        .with("itemId", itemId));
    }
}
