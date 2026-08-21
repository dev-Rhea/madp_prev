package com.madp.seed;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * COPY로 밀어넣을 행들. <b>엔티티가 아니라 값이다.</b>
 *
 * <p>JPA 엔티티로 만들면 50만 건이 영속성 컨텍스트에 올라가고, {@code save()} 루프는
 * 수십 분이 걸린다. 생성기는 순수 값만 만들고 적재는 COPY가 한다.
 */
public final class SeedRows {

    private SeedRows() {
    }

    public record Item(
            long itemId,
            String itemCode,
            String name,
            String itemType,
            String unit,
            long plantId,
            Integer leadTimeDays,
            String lotSizingPolicy,
            BigDecimal lotSize,
            BigDecimal moq,
            BigDecimal roundingValue,
            BigDecimal safetyStock,
            String setupGroup) {
    }

    public record Bom(
            long parentItemId,
            long childItemId,
            BigDecimal qtyPerUnit,
            String unit,
            BigDecimal scrapRate,
            int seq,
            LocalDate effectiveFrom) {
    }

    public record Inventory(
            long itemId,
            long warehouseId,
            BigDecimal onHandQty,
            LocalDate asOfDate) {
    }

    public record ScheduledReceipt(
            long itemId,
            LocalDate expectedDate,
            BigDecimal qty,
            String sourceType,
            String sourceRef) {
    }

    public record DemandPlan(
            long salesChannelId,
            long itemId,
            String yearMonth,
            BigDecimal targetQty,
            String status) {
    }

    /**
     * 생성 결과 전체.
     *
     * @param seededCases 의도적으로 심은 케이스 요약. 검증에서 대조한다
     */
    public record DataSet(
            List<Item> items,
            List<Bom> boms,
            List<Inventory> inventories,
            List<ScheduledReceipt> scheduledReceipts,
            List<DemandPlan> demandPlans,
            SeededCases seededCases) {
    }

    /**
     * 랜덤만 돌리면 검증하고 싶은 상황이 안 나올 수 있다. 의도적으로 심은 것들의 집계다.
     *
     * @param multiDepthItemIds 얕은 경로와 깊은 경로에 동시 등장하는 자재 — LLC 검증의 핵심
     */
    public record SeededCases(
            List<Long> multiDepthItemIds,
            int zeroStockItems,
            int longLeadTimeItems,
            int nullLeadTimeItems,
            int lotSizingItems,
            int scrapRateItems) {
    }
}
