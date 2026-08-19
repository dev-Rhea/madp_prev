package com.madp.domain.scm.domain.service;

import com.madp.common.api.dto.BomEdge;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Low-Level Code 계산기. MRP 정확도의 뿌리 두 가지 중 나머지 하나다.
 *
 * <p><b>왜 필요한가</b> — 동일 자재가 여러 레벨에 등장할 수 있다. 볼트가 완제품 바로 아래
 * (레벨 1)에도 들어가고 하위 조립품 아래(레벨 3)에도 들어간다면, 레벨 1에서 볼트의 소요량을
 * 확정해버리는 순간 레벨 3에서 발생할 소요를 놓친다. 그래서 MRP는
 * <b>그 자재가 등장하는 가장 깊은 레벨</b>까지 기다렸다가 한 번에 계산한다.
 * 그 "가장 깊은 레벨"이 Low-Level Code다.
 *
 * <p><b>알고리즘</b> — DAG의 최장 경로다. Kahn 위상 정렬로 진입차수 0인 품목(= 상위가 없는
 * 완제품)부터 흘려보내며 {@code llc[child] = max(llc[child], llc[parent] + 1)}로 갱신한다.
 * 위상 순서를 따르므로 각 품목이 갱신될 때 모든 상위 품목의 LLC가 이미 확정되어 있다.
 * O(V+E)이고 재귀가 없어 깊이에 상관없이 안전하다.
 *
 * <p><b>순환 방어</b> — 순환에 걸린 품목은 진입차수가 0으로 떨어지지 않아 큐에 들어오지
 * 못한다. 처리된 개수가 전체보다 적으면 순환이 있다는 뜻이므로 {@link LlcCycleException}
 * (ERR_SC_906)을 던진다. 등록 시점에 {@code BomCycleValidator}가 이미 막고 있지만,
 * 직접 주입된 데이터를 만날 수 있어 여기서도 방어한다.
 *
 * <p>DB·Spring 의존이 없다. BOM 간선은 호출자가 읽어서 넘긴다.
 */
public final class LowLevelCodeCalculator {

    /**
     * @param bomEdges BOM 간선. 중복은 자동으로 제거된다
     * @return 간선에 등장하는 모든 품목의 LLC
     */
    public LlcResult calculate(Collection<BomEdge> bomEdges) {
        return calculate(List.of(), bomEdges);
    }

    /**
     * @param knownItemIds BOM에 전혀 등장하지 않는 품목까지 결과에 포함시키고 싶을 때 넘긴다.
     *                     상위도 하위도 없는 품목은 LLC 0이 된다
     * @param bomEdges     BOM 간선. 중복은 자동으로 제거된다
     * @throws LlcCycleException 순환 BOM (ERR_SC_906)
     */
    public LlcResult calculate(Collection<Long> knownItemIds, Collection<BomEdge> bomEdges) {
        Objects.requireNonNull(knownItemIds, "knownItemIds must not be null");
        Objects.requireNonNull(bomEdges, "bomEdges must not be null");

        // 같은 (parent, child)가 두 번 들어오면 진입차수가 어긋나 순환으로 오판한다.
        // BOM 리비전이 겹치거나 더미 데이터가 중복 생성된 경우 실제로 발생한다.
        Set<BomEdge> distinctEdges = new LinkedHashSet<>(bomEdges);

        Set<Long> items = new LinkedHashSet<>(knownItemIds);
        Map<Long, List<Long>> childrenByParent = new HashMap<>();
        Map<Long, Integer> inDegree = new HashMap<>();

        for (BomEdge edge : distinctEdges) {
            items.add(edge.parentItemId());
            items.add(edge.childItemId());
            childrenByParent.computeIfAbsent(edge.parentItemId(), k -> new ArrayList<>())
                    .add(edge.childItemId());
            inDegree.merge(edge.childItemId(), 1, Integer::sum);
        }

        Map<Long, Integer> llc = HashMap.newHashMap(items.size());
        Deque<Long> queue = new ArrayDeque<>();
        for (Long itemId : items) {
            llc.put(itemId, 0);
            if (inDegree.getOrDefault(itemId, 0) == 0) {
                queue.add(itemId);
            }
        }

        int processed = 0;
        while (!queue.isEmpty()) {
            long parentItemId = queue.poll();
            processed++;

            int childLevel = llc.get(parentItemId) + 1;
            for (long childItemId : childrenByParent.getOrDefault(parentItemId, List.of())) {
                // 더 깊은 경로로 도달했다면 그쪽을 채택한다. 이것이 "가장 깊은 레벨" 규칙이다
                if (childLevel > llc.get(childItemId)) {
                    llc.put(childItemId, childLevel);
                }
                if (inDegree.merge(childItemId, -1, Integer::sum) == 0) {
                    queue.add(childItemId);
                }
            }
        }

        if (processed < items.size()) {
            Set<Long> unresolved = new LinkedHashSet<>();
            for (Long itemId : items) {
                if (inDegree.getOrDefault(itemId, 0) > 0) {
                    unresolved.add(itemId);
                }
            }
            throw new LlcCycleException(unresolved);
        }

        int maxLevel = 0;
        for (int level : llc.values()) {
            maxLevel = Math.max(maxLevel, level);
        }
        return new LlcResult(llc, maxLevel);
    }
}
