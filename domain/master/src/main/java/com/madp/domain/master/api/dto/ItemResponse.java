package com.madp.domain.master.api.dto;

import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.domain.master.domain.entity.Item;
import com.madp.domain.master.domain.entity.ItemType;

import java.math.BigDecimal;

/**
 * 품목 응답. 엔티티를 그대로 노출하지 않는다 — 지연 로딩과 감사 필드가 따라 나가고,
 * 9월에 엔티티가 바뀌면 API 계약이 같이 깨진다.
 */
public record ItemResponse(
        Long itemId,
        String itemCode,
        String name,
        ItemType itemType,
        String unit,
        Long plantId,
        Integer leadTimeDays,
        LotSizingPolicy lotSizingPolicy,
        BigDecimal lotSize,
        Integer poqPeriods,
        BigDecimal moq,
        BigDecimal roundingValue,
        BigDecimal safetyStock,
        String setupGroup,
        Long supplierId,
        Long version) {

    public static ItemResponse from(Item item) {
        return new ItemResponse(
                item.getId(),
                item.getItemCode(),
                item.getName(),
                item.getItemType(),
                item.getUnit(),
                item.getPlantId(),
                item.getLeadTimeDays(),
                item.getLotSizingPolicy(),
                item.getLotSize(),
                item.getPoqPeriods(),
                item.getMoq(),
                item.getRoundingValue(),
                item.getSafetyStock(),
                item.getSetupGroup(),
                item.getSupplierId(),
                item.getVersion());
    }
}
