package com.madp.domain.scm.domain.service;

import java.util.List;
import java.util.Set;

/**
 * 순환 BOM으로 LLC 계산이 중단됨 (ERR_SC_906).
 *
 * <p>등록 시점에 {@code BomCycleValidator}가 막고 있으므로 정상 경로에서는 발생하지 않는다.
 * 다만 더미 데이터 주입이나 직접 SQL로 들어온 데이터가 있을 수 있어 계산기가 스스로 방어한다.
 * MRP 배치에서는 HTTP 에러가 아니라 <b>severity=ERROR인 예외 메시지로 기록</b>되고,
 * 배치 상태는 {@code COMPLETED_WITH_ERROR}가 된다.
 */
public class LlcCycleException extends RuntimeException {

    public static final String CODE = "ERR_SC_906";

    private final List<Long> unresolvedItemIds;

    LlcCycleException(Set<Long> unresolvedItemIds) {
        super("BOM cycle detected while calculating low-level code; "
                + unresolvedItemIds.size() + " item(s) unresolved");
        this.unresolvedItemIds = unresolvedItemIds.stream().sorted().toList();
    }

    public String errorCode() {
        return CODE;
    }

    /** 위상 정렬이 끝내 소진하지 못한 품목들. 순환에 얽혀 있는 후보다. */
    public List<Long> unresolvedItemIds() {
        return unresolvedItemIds;
    }
}
