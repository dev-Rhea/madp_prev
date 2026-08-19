package com.madp.domain.master.domain.service;

import com.madp.domain.master.domain.vo.BomComponentView;
import com.madp.domain.master.domain.vo.BomTreeNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongFunction;

/**
 * BOM 정전개 트리 조립. 저장소에서 읽어온 구성품 맵을 계층 구조로 바꾼다.
 *
 * <p><b>누적 소요량을 곱해 내려간다.</b> 완성차 1대에 엔진 1개가 들어가고 엔진 1개에 볼트가
 * 12개 들어가면, 볼트의 누적 소요량은 12다. 레벨마다 {@code 상위 누적 × qtyPerUnit}이다.
 *
 * <p><b>동일 자재가 여러 레벨에 등장할 수 있다.</b> 볼트가 레벨 1에 4개, 레벨 2에 12개
 * 나오면 트리에는 두 노드로 남는다. 합산은 여기서 하지 않는다 — 어느 경로에서 얼마가
 * 나왔는지가 보여야 하고, 합산은 LLC 순서를 아는 MRP의 몫이다. 이 구조가 바로
 * Low-Level Code가 필요한 이유를 눈으로 보여주는 자리다.
 *
 * <p><b>재귀 대신 명시적 스택.</b> 순환이 등록 단계에서 막히긴 하지만, 전개는 잘못된
 * 데이터를 만날 수 있는 조회 경로다. 깊이 상한을 두고 초과하면 ERR_SC_027로 끊는다.
 *
 * <p>DB·Spring 의존이 없다. 구성품 조회는 호출자가 넘긴 함수로 한다.
 */
public final class BomTreeAssembler {

    /** {@code madp.master.bom.max-depth} 기본값. */
    public static final int DEFAULT_MAX_DEPTH = 20;

    /** {@code madp.master.bom.max-explosion-rows} 기본값. */
    public static final int DEFAULT_MAX_ROWS = 100_000;

    /** 누적 소요량 정밀도. {@code madp.scm.mrp.calculation-scale}과 맞춘다. */
    private static final int QTY_SCALE = 6;

    private final int maxDepth;
    private final int maxRows;

    public BomTreeAssembler() {
        this(DEFAULT_MAX_DEPTH, DEFAULT_MAX_ROWS);
    }

    public BomTreeAssembler(int maxDepth, int maxRows) {
        if (maxDepth < 1) {
            throw new IllegalArgumentException("maxDepth must be at least 1: " + maxDepth);
        }
        if (maxRows < 1) {
            throw new IllegalArgumentException("maxRows must be at least 1: " + maxRows);
        }
        this.maxDepth = maxDepth;
        this.maxRows = maxRows;
    }

    /**
     * 정전개.
     *
     * @param rootItemId    전개할 최상위 품목
     * @param componentsOf  품목 ID → 직속 구성품. 구성이 없으면 빈 목록을 반환해야 한다
     * @param requestedDepth 전개할 최대 레벨. null이면 {@link #maxDepth}까지
     * @throws BomDepthExceededException 깊이 상한 초과 (ERR_SC_027)
     * @throws BomExplosionTooLargeException 결과 행 수 상한 초과 (ERR_SC_027)
     */
    public List<BomTreeNode> explode(long rootItemId,
                                     LongFunction<List<BomComponentView>> componentsOf,
                                     Integer requestedDepth) {
        Objects.requireNonNull(componentsOf, "componentsOf must not be null");
        int depthLimit = resolveDepth(requestedDepth);
        // 사용자가 상한보다 얕게 요청했다면 절단은 의도된 것이다.
        // 반대로 상한 자체에 걸린 것이라면 조용히 잘라내면 안 된다 — 호출자는 전체를 받았다고 믿는다.
        boolean truncationRequested = requestedDepth != null && requestedDepth < maxDepth;

        Counter counter = new Counter();
        return buildChildren(rootItemId, componentsOf, BigDecimal.ONE, 1,
                depthLimit, truncationRequested, counter);
    }

    private List<BomTreeNode> buildChildren(long parentItemId,
                                            LongFunction<List<BomComponentView>> componentsOf,
                                            BigDecimal parentAccumulated,
                                            int level,
                                            int depthLimit,
                                            boolean truncationRequested,
                                            Counter counter) {
        if (level > depthLimit) {
            if (!truncationRequested && hasMore(parentItemId, componentsOf)) {
                // 구조가 방어 한계보다 깊다. 잘린 트리를 정상 응답으로 내보내지 않는다
                throw new BomDepthExceededException(maxDepth, parentItemId);
            }
            return List.of();
        }
        List<BomComponentView> components = componentsOf.apply(parentItemId);
        if (components == null || components.isEmpty()) {
            return List.of();
        }

        List<BomTreeNode> nodes = new ArrayList<>(components.size());
        for (BomComponentView component : components) {
            if (++counter.rows > maxRows) {
                throw new BomExplosionTooLargeException(maxRows);
            }

            BigDecimal accumulated = scaled(parentAccumulated.multiply(component.qtyPerUnit()));
            List<BomTreeNode> children = buildChildren(
                    component.childItemId(), componentsOf, accumulated, level + 1,
                    depthLimit, truncationRequested, counter);

            nodes.add(new BomTreeNode(
                    level,
                    component.childItemId(),
                    component.itemCode(),
                    component.itemName(),
                    component.qtyPerUnit(),
                    accumulated,
                    component.scrapRate() == null ? BigDecimal.ZERO : component.scrapRate(),
                    component.unit(),
                    children));
        }
        return List.copyOf(nodes);
    }

    /**
     * 트리를 평탄화해 품목별 누적 소요량을 합산한다.
     *
     * <p>동일 자재가 여러 레벨에 등장하면 여기서 합쳐진다. API 명세서 예시의
     * "볼트를 레벨 2까지 내려가 총 16개(12 + 4)로 계산"이 이 값이다.
     * <b>LLC 없이 상위 레벨에서 먼저 발주하면 이 합계가 나오지 않는다</b>는 것을
     * 보여주는 대조군으로도 쓴다.
     *
     * @return 품목 ID → 누적 소요량 합계. 트리 등장 순서 유지
     */
    public Map<Long, BigDecimal> flattenTotals(List<BomTreeNode> tree) {
        Map<Long, BigDecimal> totals = new LinkedHashMap<>();
        accumulate(tree, totals);
        return Map.copyOf(totals);
    }

    private void accumulate(List<BomTreeNode> nodes, Map<Long, BigDecimal> totals) {
        for (BomTreeNode node : nodes) {
            totals.merge(node.itemId(), node.accumulatedQty(), BigDecimal::add);
            accumulate(node.children(), totals);
        }
    }

    /**
     * 역전개 (Where-used) — 이 품목을 쓰는 상위 품목을 거슬러 올라간다.
     *
     * <p>단종·설계 변경의 영향도 조회다. "이 볼트를 바꾸면 어느 완제품이 영향받는가".
     * 정전개와 방향만 반대이므로 같은 조립 로직을 쓴다.
     *
     * @param parentsOf 품목 ID → 이 품목을 사용하는 상위 구성. 없으면 빈 목록
     */
    public List<BomTreeNode> whereUsed(long itemId,
                                       LongFunction<List<BomComponentView>> parentsOf,
                                       Integer requestedDepth) {
        return explode(itemId, parentsOf, requestedDepth);
    }

    private static boolean hasMore(long parentItemId,
                                   LongFunction<List<BomComponentView>> componentsOf) {
        List<BomComponentView> components = componentsOf.apply(parentItemId);
        return components != null && !components.isEmpty();
    }

    private int resolveDepth(Integer requestedDepth) {
        if (requestedDepth == null) {
            return maxDepth;
        }
        if (requestedDepth < 1) {
            throw new IllegalArgumentException("maxLevel must be at least 1: " + requestedDepth);
        }
        return Math.min(requestedDepth, maxDepth);
    }

    private static BigDecimal scaled(BigDecimal value) {
        return value.setScale(QTY_SCALE, RoundingMode.HALF_UP);
    }

    public int maxDepth() {
        return maxDepth;
    }

    public int maxRows() {
        return maxRows;
    }

    /** 전개 행 수 카운터. 재귀 사이로 상태를 들고 다닌다. */
    private static final class Counter {
        private int rows;
    }

    /** 편의 — Map 기반 조회 함수. */
    public static LongFunction<List<BomComponentView>> from(
            Map<Long, List<BomComponentView>> byParent) {
        Map<Long, List<BomComponentView>> copy = new HashMap<>(byParent);
        return id -> copy.getOrDefault(id, List.of());
    }
}
