package com.madp.domain.master.domain.vo;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * BOM 전개 트리의 노드 하나.
 *
 * <p><b>{@code accumulatedQty}가 이 트리의 핵심이다.</b> 최상위 1단위를 만들 때 이 품목이
 * 총 몇 개 필요한지다. 레벨을 내려가며 {@code qtyPerUnit}을 누적 곱한 값이다.
 *
 * <p><b>이 값을 MRP가 그대로 쓰지는 않는다.</b> 여기는 조회·검증용 누적이고, MRP는
 * 스크랩률과 LLC 순서까지 반영해 {@code GrossRequirementCalculator}로 다시 계산한다.
 * 두 값을 대조하면 전개 로직의 정확성을 교차 검증할 수 있다.
 *
 * @param level          최상위로부터의 깊이. 직속 구성품이 1
 * @param accumulatedQty 최상위 1단위 기준 누적 소요량
 */
public record BomTreeNode(
        int level,
        long itemId,
        String itemCode,
        String itemName,
        BigDecimal qtyPerUnit,
        BigDecimal accumulatedQty,
        BigDecimal scrapRate,
        String unit,
        List<BomTreeNode> children) {

    public BomTreeNode {
        Objects.requireNonNull(qtyPerUnit, "qtyPerUnit must not be null");
        Objects.requireNonNull(accumulatedQty, "accumulatedQty must not be null");
        children = List.copyOf(Objects.requireNonNull(children, "children must not be null"));
    }

    public boolean isLeaf() {
        return children.isEmpty();
    }

    /** 이 노드를 뿌리로 하는 서브트리의 전체 노드 수. */
    public int size() {
        int total = 1;
        for (BomTreeNode child : children) {
            total += child.size();
        }
        return total;
    }
}
