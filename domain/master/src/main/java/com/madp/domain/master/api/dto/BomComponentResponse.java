package com.madp.domain.master.api.dto;

import com.madp.domain.master.domain.vo.BomComponentView;

import java.math.BigDecimal;

/** 직속 구성 조회 응답 — {@code GET /api/v1/boms/{itemId}}. */
public record BomComponentResponse(
        long childItemId,
        String itemCode,
        String itemName,
        BigDecimal qtyPerUnit,
        BigDecimal scrapRate,
        String unit,
        int seq) {

    public static BomComponentResponse from(BomComponentView view) {
        return new BomComponentResponse(
                view.childItemId(), view.itemCode(), view.itemName(),
                view.qtyPerUnit(), view.scrapRate(), view.unit(), view.seq());
    }
}
