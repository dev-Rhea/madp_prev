package com.madp.common.api.dto;

/**
 * BOM 간선 하나. 도메인 간 BOM 구조를 주고받는 최소 단위다.
 *
 * <p>common-api에는 Spring·JPA 의존을 넣지 않는다. 여기에 프레임워크가 들어오는 순간
 * Port가 아니라 구현 세부가 된다. 9월 서비스 분리 시 이 타입은 contract 모듈로 그대로 이동한다.
 *
 * @param parentItemId 상위 품목 ID
 * @param childItemId  하위 품목 ID
 */
public record BomEdge(long parentItemId, long childItemId) {

    public BomEdge {
        if (parentItemId <= 0) {
            throw new IllegalArgumentException("parentItemId must be positive: " + parentItemId);
        }
        if (childItemId <= 0) {
            throw new IllegalArgumentException("childItemId must be positive: " + childItemId);
        }
    }

    /** 자기 자신을 하위 품목으로 지정한 간선인지 (ERR_SC_021). */
    public boolean isSelfReference() {
        return parentItemId == childItemId;
    }
}
