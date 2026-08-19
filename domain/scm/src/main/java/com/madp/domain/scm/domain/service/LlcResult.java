package com.madp.domain.scm.domain.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Low-Level Code 계산 결과.
 *
 * @param levelByItemId 품목 ID → LLC. 0이 최상위(완제품)
 * @param maxLevel      가장 깊은 레벨. 품목이 없으면 0
 */
public record LlcResult(Map<Long, Integer> levelByItemId, int maxLevel) {

    public LlcResult {
        levelByItemId = Map.copyOf(levelByItemId);
    }

    /**
     * @throws IllegalArgumentException 계산 대상에 없던 품목
     */
    public int levelOf(long itemId) {
        Integer level = levelByItemId.get(itemId);
        if (level == null) {
            throw new IllegalArgumentException("item not included in LLC calculation: " + itemId);
        }
        return level;
    }

    /**
     * 레벨별 품목 목록. 인덱스가 곧 레벨이다.
     *
     * <p>MRP는 레벨 0부터 순서대로 처리해야 한다 — 상위 레벨의 순소요량이 확정되어야
     * 하위 레벨의 총소요량을 낼 수 있기 때문이다. 이 메서드가 그 처리 순서를 그대로 준다.
     * 배치에서는 이 목록이 곧 청크 경계가 된다.
     *
     * @return 각 레벨의 품목 ID (오름차순 정렬). 품목이 없으면 빈 목록
     */
    public List<List<Long>> itemsByLevel() {
        if (levelByItemId.isEmpty()) {
            return List.of();
        }

        List<List<Long>> byLevel = new ArrayList<>(maxLevel + 1);
        for (int i = 0; i <= maxLevel; i++) {
            byLevel.add(new ArrayList<>());
        }
        levelByItemId.forEach((itemId, level) -> byLevel.get(level).add(itemId));

        List<List<Long>> result = new ArrayList<>(byLevel.size());
        for (List<Long> items : byLevel) {
            Collections.sort(items);
            result.add(List.copyOf(items));
        }
        return List.copyOf(result);
    }

    public int itemCount() {
        return levelByItemId.size();
    }
}
