package com.madp.domain.master.domain.service;

import java.util.List;

/**
 * BOM 순환 참조 (ERR_SC_020) 또는 자기 참조 (ERR_SC_021).
 *
 * <p>{@link #cyclePath()}는 순환을 이루는 품목 ID를 순서대로 담으며, 첫 원소와 마지막
 * 원소가 같다. 예: {@code [1001, 2001, 3001, 1001]}. 이 값을 에러 응답의
 * {@code error.detail.cyclePath}에 그대로 실어 보내면 어느 경로가 문제인지 바로 보인다.
 */
public class BomCycleException extends BomStructureException {

    public static final String CODE_CYCLE = "ERR_SC_020";
    public static final String CODE_SELF_REFERENCE = "ERR_SC_021";

    private final List<Long> cyclePath;

    private BomCycleException(String errorCode, String message, List<Long> cyclePath) {
        super(errorCode, message);
        this.cyclePath = List.copyOf(cyclePath);
    }

    static BomCycleException cycle(List<Long> cyclePath) {
        return new BomCycleException(CODE_CYCLE, "BOM cycle detected: " + cyclePath, cyclePath);
    }

    static BomCycleException selfReference(long itemId) {
        return new BomCycleException(
                CODE_SELF_REFERENCE,
                "item cannot be its own component: " + itemId,
                List.of(itemId, itemId));
    }

    /** 순환 경로. 첫 원소 == 마지막 원소. */
    public List<Long> cyclePath() {
        return cyclePath;
    }

    public boolean isSelfReference() {
        return CODE_SELF_REFERENCE.equals(errorCode());
    }
}
