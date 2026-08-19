package com.madp.domain.master.domain.service;

import java.util.List;

/**
 * 저장된 BOM에서 특정 상위 품목의 하위 품목을 읽어오는 통로.
 *
 * <p>{@link BomCycleValidator}를 DB에서 떼어놓기 위한 인터페이스다. 운영에서는
 * Repository 구현체를 넘기고, 단위 테스트에서는 {@code Map::get} 한 줄을 넘긴다.
 * 덕분에 검증기 자체는 DB·Spring 없이 테스트된다.
 */
@FunctionalInterface
public interface BomEdgeProvider {

    /**
     * @param parentItemId 상위 품목 ID
     * @return 하위 품목 ID 목록. 하위가 없으면 빈 목록. {@code null}도 빈 목록으로 취급한다
     */
    List<Long> childrenOf(long parentItemId);
}
