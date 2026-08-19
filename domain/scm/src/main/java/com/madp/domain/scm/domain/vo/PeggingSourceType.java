package com.madp.domain.scm.domain.vo;

/**
 * Pegging 노드의 종류.
 */
public enum PeggingSourceType {

    /** 최상위 수요. 더 거슬러 올라갈 곳이 없다 — 확정된 생산계획. */
    DEMAND,

    /** 중간 품목의 소요. 이 품목의 소요도 다시 누군가에게서 왔다. */
    ITEM
}
