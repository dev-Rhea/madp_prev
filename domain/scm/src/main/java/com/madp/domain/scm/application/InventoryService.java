package com.madp.domain.scm.application;

import com.madp.common.api.ItemQueryPort;
import com.madp.common.api.dto.ItemInfo;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.common.web.response.PageResponse;
import com.madp.domain.scm.api.dto.ScmDtos.InventoryResponse;
import com.madp.domain.scm.api.dto.ScmDtos.ScheduledReceiptRequest;
import com.madp.domain.scm.api.dto.ScmDtos.ScheduledReceiptResponse;
import com.madp.domain.scm.domain.entity.Inventory;
import com.madp.domain.scm.domain.entity.ScheduledReceipt;
import com.madp.domain.scm.domain.repository.InventoryRepository;
import com.madp.domain.scm.domain.repository.ScheduledReceiptRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 재고 · 입고예정 조회.
 *
 * <p>MRP 순소요량의 두 입력을 제공한다. 계산 자체는 {@code NetRequirementCalculator}가
 * 하고, 여기는 값을 모아 넘기는 역할이다.
 */
@Service
@Transactional(readOnly = true)
public class InventoryService {

    private final InventoryRepository inventoryRepository;
    private final ScheduledReceiptRepository scheduledReceiptRepository;
    private final ItemQueryPort itemQueryPort;

    public InventoryService(InventoryRepository inventoryRepository,
                            ScheduledReceiptRepository scheduledReceiptRepository,
                            @ScmMasterData ItemQueryPort itemQueryPort) {
        this.inventoryRepository = inventoryRepository;
        this.scheduledReceiptRepository = scheduledReceiptRepository;
        this.itemQueryPort = itemQueryPort;
    }

    /**
     * 재고 목록.
     *
     * @param belowSafety true면 안전재고 미달만. 안전재고는 품목 마스터에 있으므로
     *                    조회 후 걸러낸다 — 스키마가 달라 조인할 수 없다
     */
    public PageResponse<InventoryResponse> search(Long warehouseId, Long itemId,
                                                  boolean belowSafety, int page, int size) {
        validatePaging(page, size);
        long offset = (long) page * size;

        List<Inventory> found = inventoryRepository.search(warehouseId, itemId, offset, size);
        if (!belowSafety) {
            return PageResponse.of(
                    found.stream().map(InventoryResponse::from).toList(),
                    page, size, inventoryRepository.countBy(warehouseId, itemId));
        }

        // 안전재고 미달 필터. 품목을 한 번에 조회해 N+1을 피한다
        Map<Long, ItemInfo> items = itemQueryPort
                .findAllByIds(found.stream().map(Inventory::getItemId).distinct().toList())
                .stream()
                .collect(Collectors.toMap(ItemInfo::itemId, Function.identity()));

        List<InventoryResponse> filtered = found.stream()
                .filter(inv -> {
                    ItemInfo item = items.get(inv.getItemId());
                    return item != null && inv.isBelowSafetyStock(item.safetyStock());
                })
                .map(InventoryResponse::from)
                .toList();

        // 필터가 페이지 안에서 걸러내므로 총 건수는 필터 후 기준으로 줄 수 없다.
        // 정확한 총계가 필요하면 안전재고를 scm 쪽 Read-Model로 복제해야 한다 (9월)
        return PageResponse.of(filtered, page, size, filtered.size());
    }

    /**
     * @throws BusinessException 재고 없음 (ERR_SC_040)
     */
    public InventoryResponse get(Long itemId, Long warehouseId) {
        return InventoryResponse.from(inventoryRepository.find(itemId, warehouseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_SC_040)
                        .with("itemId", itemId)
                        .with("warehouseId", warehouseId)));
    }

    /**
     * 품목의 전 창고 가용 재고 합계. MRP 순소요량의 입력이다.
     *
     * <p>재고가 없으면 0이다 — 예외가 아니다. 신규 품목은 재고 행이 없는 것이 정상이다.
     */
    public BigDecimal totalAvailableQty(Long itemId) {
        return inventoryRepository.findByItemId(itemId).stream()
                .map(Inventory::availableQty)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * 소요일 이전에 도착하는 입고예정 합계. MRP 순소요량의 입력이다.
     *
     * <p>소요일 당일 도착은 빠진다 — require_date는 "그날 시작 시점에 자재가 있어야
     * 한다"는 뜻이므로 전날까지 들어와야 한다.
     */
    public BigDecimal scheduledReceiptQty(Long itemId, LocalDate requireDate) {
        return scheduledReceiptRepository.findArrivingBefore(itemId, requireDate).stream()
                .map(ScheduledReceipt::getQty)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * 입고예정 등록. 8월에는 수동으로 MRP 입력을 채운다 — 구매 모듈은 9월이다.
     *
     * @throws BusinessException 품목 없음 (ERR_SC_001)
     */
    @Transactional
    public ScheduledReceiptResponse createScheduledReceipt(ScheduledReceiptRequest request) {
        if (!itemQueryPort.exists(request.itemId())) {
            throw new BusinessException(ErrorCode.ERR_SC_001).with("itemId", request.itemId());
        }
        ScheduledReceipt receipt = ScheduledReceipt.create(
                request.itemId(), request.expectedDate(), request.qty(),
                request.sourceType(), request.sourceRef());

        return ScheduledReceiptResponse.from(scheduledReceiptRepository.save(receipt));
    }

    /**
     * @throws BusinessException 조회 기간 오류 (ERR_SC_066)
     */
    public List<ScheduledReceiptResponse> searchScheduledReceipts(
            Long itemId, LocalDate from, LocalDate to) {

        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException(ErrorCode.ERR_SC_066)
                    .with("from", from.toString())
                    .with("to", to.toString());
        }
        return scheduledReceiptRepository.search(itemId, from, to).stream()
                .map(ScheduledReceiptResponse::from)
                .toList();
    }

    /** 재고 조회. 없으면 빈 값 — 신규 품목은 재고 행이 없는 것이 정상이다. */
    public Optional<Inventory> findRaw(Long itemId, Long warehouseId) {
        return inventoryRepository.find(itemId, warehouseId);
    }

    private void validatePaging(int page, int size) {
        if (page < 0) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, "page must not be negative")
                    .onField("page");
        }
        if (size < 1 || size > 200) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, "size must be between 1 and 200")
                    .onField("size");
        }
    }
}
