package com.madp.domain.master.application;

import com.madp.common.jpa.CacheNames;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.common.web.response.PageResponse;
import com.madp.domain.master.api.dto.ItemCreateRequest;
import com.madp.domain.master.api.dto.ItemResponse;
import com.madp.domain.master.api.dto.ItemUpdateRequest;
import com.madp.domain.master.domain.entity.Item;
import com.madp.domain.master.domain.repository.BomRepository;
import com.madp.domain.master.domain.repository.ItemQueryRepository;
import com.madp.domain.master.domain.repository.ItemRepository;
import com.madp.domain.master.domain.vo.ItemSearchCondition;
import com.madp.domain.master.infrastructure.outbox.MasterEventPublisher;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * 품목 UseCase. 트랜잭션 경계가 여기다.
 *
 * <p><b>트랜잭션을 모듈 안에서 닫는다.</b> 모놀리식이라 다른 도메인까지 한 트랜잭션으로
 * 묶을 수 있지만, 그렇게 하면 9월 분리 시점에 Saga가 필요해진다. 처음부터 경계를 지킨다.
 *
 * <p>검증은 두 층으로 나뉜다 — 형식은 Controller의 Bean Validation, 비즈니스 규칙은
 * 엔티티. 서비스는 <b>저장소를 봐야 알 수 있는 것</b>(코드 중복, 존재 여부)만 확인한다.
 */
@Service
@Transactional(readOnly = true)
public class ItemService {

    private final ItemRepository itemRepository;
    private final ItemQueryRepository itemQueryRepository;
    private final BomRepository bomRepository;
    private final MasterEventPublisher eventPublisher;
    private final Clock clock;

    public ItemService(ItemRepository itemRepository,
                       ItemQueryRepository itemQueryRepository,
                       BomRepository bomRepository,
                       MasterEventPublisher eventPublisher,
                       Clock clock) {
        this.itemRepository = itemRepository;
        this.itemQueryRepository = itemQueryRepository;
        this.bomRepository = bomRepository;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    /**
     * 저장하고 스냅샷을 낸다 (MSA ③).
     *
     * <p><b>flush가 먼저다.</b> 낙관적 락 버전은 flush 때 올라간다. 그 전에 스냅샷을 만들면
     * 수정 이벤트가 수정 전 버전을 싣고, 소비자는 이미 가진 버전이라며 버린다 —
     * 수정이 Read-Model에 영영 닿지 않는다.
     */
    private Item saveAndPublish(Item item) {
        Item saved = itemRepository.saveAndFlush(item);
        eventPublisher.publish(MasterSnapshots.item(saved, Instant.now(clock)));
        return saved;
    }

    /**
     * @throws BusinessException 코드 중복 (ERR_SC_002)
     */
    @Transactional
    public ItemResponse create(ItemCreateRequest request) {
        if (itemRepository.existsByItemCode(request.itemCode())) {
            throw new BusinessException(ErrorCode.ERR_SC_002)
                    .onField("itemCode")
                    .with("itemCode", request.itemCode());
        }

        Item item = Item.create(
                        request.itemCode(), request.name(), request.itemType(),
                        request.unit(), request.plantId())
                .withPlanningPolicy(
                        request.leadTimeDays(), request.lotSizingPolicy(), request.lotSize(),
                        request.poqPeriods(), request.moq(), request.roundingValue(),
                        request.safetyStock())
                .withSetupGroup(request.setupGroup())
                .withSupplier(request.supplierId());

        return ItemResponse.from(saveAndPublish(item));
    }

    /**
     * <p>캐시를 무효화한다. 기준정보가 바뀌었는데 캐시가 남아 있으면 MRP가 낡은
     * 리드타임·Lot Sizing으로 계산한다 — 결과가 조용히 틀리는 전형적인 경로다.
     *
     * @throws BusinessException 품목 없음 (ERR_SC_001)
     */
    @Transactional
    @CacheEvict(cacheNames = CacheNames.ITEM, key = "#itemId")
    public ItemResponse update(Long itemId, ItemUpdateRequest request) {
        Item item = getOrThrow(itemId);

        item.update(request.name(), request.itemType(), request.unit(), request.plantId());
        item.withPlanningPolicy(
                        request.leadTimeDays(), request.lotSizingPolicy(), request.lotSize(),
                        request.poqPeriods(), request.moq(), request.roundingValue(),
                        request.safetyStock())
                .withSetupGroup(request.setupGroup())
                .withSupplier(request.supplierId());

        return ItemResponse.from(saveAndPublish(item));
    }

    /**
     * 논리 삭제.
     *
     * <p>물리 삭제하지 않는 이유는 계획 이력이 품목을 ID로 참조하기 때문이다. 지워버리면
     * 과거 MRP 결과에서 "무엇을 발주했는지"를 해석할 수 없게 된다.
     *
     * <p><b>다른 품목의 구성품으로 쓰이고 있으면 거부한다</b>(ERR_SC_006). 지워버리면
     * 상위 품목의 BOM 전개가 중간에서 끊기고, MRP는 그 자재의 소요를 조용히 누락한다.
     * 삭제하려면 BOM에서 먼저 빼야 한다.
     *
     * @throws BusinessException 품목 없음 (ERR_SC_001), 사용 중 (ERR_SC_006)
     */
    @Transactional
    @CacheEvict(cacheNames = CacheNames.ITEM, key = "#itemId")
    public void delete(Long itemId) {
        Item item = getOrThrow(itemId);
        if (bomRepository.isUsedAsComponent(itemId)) {
            throw new BusinessException(ErrorCode.ERR_SC_006)
                    .with("itemId", itemId)
                    .with("reason", "used as a BOM component");
        }
        item.delete();
        saveAndPublish(item);
    }

    /**
     * 단건 조회. Redis 캐싱 대상이다 — MRP와 BOM 전개가 품목 기준정보를 반복 조회한다.
     *
     * <p>목록 조회는 캐싱하지 않는다. 조건 조합마다 키가 생겨 적중률이 낮고,
     * 품목 하나만 바뀌어도 어느 키를 지워야 할지 알 수 없다.
     */
    @Cacheable(cacheNames = CacheNames.ITEM, key = "#itemId")
    public ItemResponse get(Long itemId) {
        return ItemResponse.from(getOrThrow(itemId));
    }

    /**
     * 동적 조회. 조건이 전부 null이면 전체 목록이 된다.
     *
     * <p>총 건수를 세므로 오프셋 페이징이다. 품목은 10만 건 규모라 감당되지만,
     * MRP 결과·생산순서처럼 수십만 건인 목록은 커서 페이징을 쓴다.
     */
    public PageResponse<ItemResponse> search(ItemSearchCondition condition, int page, int size) {
        if (page < 0) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, "page must not be negative")
                    .onField("page");
        }
        if (size < 1 || size > 200) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, "size must be between 1 and 200")
                    .onField("size");
        }

        long offset = (long) page * size;
        List<ItemResponse> content = itemQueryRepository.search(condition, offset, size).stream()
                .map(ItemResponse::from)
                .toList();
        long total = itemQueryRepository.countBy(condition);

        return PageResponse.of(content, page, size, total);
    }

    private Item getOrThrow(Long itemId) {
        return itemRepository.findById(itemId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_SC_001)
                        .with("itemId", itemId));
    }
}
