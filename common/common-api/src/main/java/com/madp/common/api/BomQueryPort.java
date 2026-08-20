package com.madp.common.api;

import com.madp.common.api.dto.BomEdge;

import java.util.List;

/**
 * BOM 구조 조회 Port. scm이 Low-Level Code를 계산하려면 BOM 그래프 전체가 필요하다.
 *
 * <p>scm이 master를 직접 참조하면 ArchUnit에 걸리고 9월 분리 시 순환 의존이 된다.
 */
public interface BomQueryPort {

    /**
     * 활성 BOM 간선 전체.
     *
     * <p><b>LLC는 그래프 전체를 봐야 계산된다.</b> 한 자재의 레벨은 다른 경로의 깊이에
     * 좌우되므로 부분 조회로는 답이 나오지 않는다. 50만 건 규모라 배치에서만 호출하고,
     * 조회 API 경로에서는 쓰지 않는다.
     */
    List<BomEdge> findAllActiveEdges();

    /** BOM에 등장하는 모든 품목 ID. 간선이 없는 품목까지 LLC 0으로 넣으려면 필요하다. */
    List<Long> findAllItemIdsInBom();
}
