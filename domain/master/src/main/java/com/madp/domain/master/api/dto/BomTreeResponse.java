package com.madp.domain.master.api.dto;

import com.madp.domain.master.domain.vo.BomTreeNode;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * BOM 전개 응답.
 *
 * @param tree          계층 구조
 * @param totalNodes    전개된 노드 수
 * @param maxLevel      실제 도달한 최대 레벨
 * @param flattenTotals 품목별 누적 소요량 합계 — <b>동일 자재가 여러 레벨에 등장하면 합쳐진다</b>
 */
public record BomTreeResponse(
        long itemId,
        List<BomTreeNode> tree,
        int totalNodes,
        int maxLevel,
        Map<Long, BigDecimal> flattenTotals) {

    public static BomTreeResponse of(long itemId, List<BomTreeNode> tree,
                                     Map<Long, BigDecimal> flattenTotals) {
        int totalNodes = tree.stream().mapToInt(BomTreeNode::size).sum();
        return new BomTreeResponse(itemId, tree, totalNodes, deepestLevel(tree), flattenTotals);
    }

    private static int deepestLevel(List<BomTreeNode> nodes) {
        int deepest = 0;
        for (BomTreeNode node : nodes) {
            deepest = Math.max(deepest, Math.max(node.level(), deepestLevel(node.children())));
        }
        return deepest;
    }
}
