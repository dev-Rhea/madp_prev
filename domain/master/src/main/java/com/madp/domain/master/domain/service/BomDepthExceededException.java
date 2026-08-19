package com.madp.domain.master.domain.service;

/**
 * BOM 전개 최대 깊이 초과 (ERR_SC_027).
 *
 * <p>순환은 아니지만 비정상적으로 깊은 구조를 막는 방어선이다. 순환 검증이 정상 동작하는 한
 * 실제로 걸릴 일은 드물지만, 기준정보가 잘못 들어왔을 때 전개가 폭주하는 것을 여기서 끊는다.
 */
public class BomDepthExceededException extends BomStructureException {

    public static final String CODE = "ERR_SC_027";

    private final int maxDepth;
    private final long itemIdAtLimit;

    BomDepthExceededException(int maxDepth, long itemIdAtLimit) {
        super(CODE, "BOM depth exceeded " + maxDepth + " at item " + itemIdAtLimit);
        this.maxDepth = maxDepth;
        this.itemIdAtLimit = itemIdAtLimit;
    }

    public int maxDepth() {
        return maxDepth;
    }

    /** 한계에 도달한 지점의 품목 ID. */
    public long itemIdAtLimit() {
        return itemIdAtLimit;
    }
}
