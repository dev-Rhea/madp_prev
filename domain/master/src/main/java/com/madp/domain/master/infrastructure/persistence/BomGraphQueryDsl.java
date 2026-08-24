package com.madp.domain.master.infrastructure.persistence;

import com.madp.common.api.dto.BomComponent;
import com.madp.common.api.dto.BomEdge;
import com.madp.domain.master.domain.entity.QBom;
import com.querydsl.core.types.Projections;
import com.querydsl.jpa.impl.JPAQueryFactory;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * BOM 그래프 전체 조회 — LLC 계산 입력.
 *
 * <p><b>엔티티가 아니라 간선 값만 가져온다.</b> 50만 건을 엔티티로 로드하면 영속성
 * 컨텍스트가 그만큼 부풀고 GC가 돈다. LLC 계산에 필요한 건 (parent, child) 두 컬럼뿐이다.
 */
@Repository
public class BomGraphQueryDsl {

    private static final QBom bom = QBom.bom;

    private final JPAQueryFactory queryFactory;

    public BomGraphQueryDsl(JPAQueryFactory queryFactory) {
        this.queryFactory = queryFactory;
    }

    public List<BomEdge> findAllActiveEdges() {
        return queryFactory
                .select(Projections.constructor(BomEdge.class,
                        bom.parentItemId, bom.childItemId))
                .from(bom)
                .where(bom.active.isTrue())
                .fetch();
    }

    /** 소요량·스크랩률까지. MRP 전개의 입력이다. */
    public List<BomComponent> findAllComponents() {
        return queryFactory
                .select(Projections.constructor(BomComponent.class,
                        bom.parentItemId, bom.childItemId, bom.qtyPerUnit, bom.scrapRate))
                .from(bom)
                .where(bom.active.isTrue())
                .orderBy(bom.parentItemId.asc(), bom.seq.asc())
                .fetch();
    }

    /** 상위·하위에 등장하는 품목 ID 전체 (중복 제거). */
    public List<Long> findAllItemIdsInBom() {
        Set<Long> ids = new LinkedHashSet<>(
                queryFactory.select(bom.parentItemId).from(bom).where(bom.active.isTrue()).fetch());
        ids.addAll(
                queryFactory.select(bom.childItemId).from(bom).where(bom.active.isTrue()).fetch());
        return List.copyOf(ids);
    }
}
