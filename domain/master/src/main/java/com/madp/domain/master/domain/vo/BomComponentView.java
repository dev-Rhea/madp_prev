package com.madp.domain.master.domain.vo;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * BOM 전개에 필요한 구성품 한 줄. 저장소가 품목 정보까지 조인해 채워준다.
 *
 * <p>전개 결과는 화면에 코드·이름이 함께 나가야 하는데, 트리를 만든 뒤 노드마다 품목을
 * 다시 조회하면 N+1이 된다. 조회 시점에 한 번에 붙여온다.
 *
 * @param childItemId 하위 품목 ID
 * @param itemCode    하위 품목 코드
 * @param itemName    하위 품목명
 * @param qtyPerUnit  상위 1단위당 소요량
 * @param scrapRate   스크랩률. null이면 0
 * @param unit        수량 단위
 * @param seq         표시 순서
 */
public record BomComponentView(
        long childItemId,
        String itemCode,
        String itemName,
        BigDecimal qtyPerUnit,
        BigDecimal scrapRate,
        String unit,
        int seq) {

    public BomComponentView {
        Objects.requireNonNull(qtyPerUnit, "qtyPerUnit must not be null");
        if (qtyPerUnit.signum() <= 0) {
            throw new IllegalArgumentException("qtyPerUnit must be positive: " + qtyPerUnit);
        }
    }
}
