package com.madp.domain.master.infrastructure.persistence;

import com.madp.domain.master.domain.entity.QBom;
import com.madp.domain.master.domain.entity.QItem;
import com.madp.domain.master.domain.vo.BomComponentView;
import com.querydsl.core.types.Projections;
import com.querydsl.jpa.impl.JPAQueryFactory;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * BOM 전개 조회 — Querydsl.
 *
 * <p><b>품목 정보를 조인해서 가져온다.</b> 트리를 만든 뒤 노드마다 품목을 조회하면
 * 전개 결과 행 수만큼 쿼리가 나간다(N+1). 5레벨 전개면 수천 번이다.
 *
 * <p><b>스키마 간 FK가 없으므로 명시적 조인이다.</b> {@code item}과 {@code bom}은 같은
 * {@code master_db}라 조인 자체는 가능하다. 9월에 scm이 분리되면 이 경로는 Read-Model
 * 조인으로 바뀐다.
 */
@Repository
public class BomQueryDsl {

    private static final QBom bom = QBom.bom;
    private static final QItem item = QItem.item;

    private final JPAQueryFactory queryFactory;

    public BomQueryDsl(JPAQueryFactory queryFactory) {
        this.queryFactory = queryFactory;
    }

    /** 직속 구성품 + 하위 품목 정보. seq 순. */
    public List<BomComponentView> findComponents(long parentItemId) {
        return queryFactory
                .select(Projections.constructor(BomComponentView.class,
                        bom.childItemId, item.itemCode, item.name,
                        bom.qtyPerUnit, bom.scrapRate, bom.unit, bom.seq))
                .from(bom)
                .join(item).on(item.id.eq(bom.childItemId))
                .where(bom.parentItemId.eq(parentItemId)
                        .and(bom.active.isTrue())
                        .and(item.deleted.isFalse()))
                .orderBy(bom.seq.asc(), bom.childItemId.asc())
                .fetch();
    }

    /** 직속 상위 + 상위 품목 정보. 역전개용이라 조인 방향이 반대다. */
    public List<BomComponentView> findParents(long childItemId) {
        return queryFactory
                .select(Projections.constructor(BomComponentView.class,
                        bom.parentItemId, item.itemCode, item.name,
                        bom.qtyPerUnit, bom.scrapRate, bom.unit, bom.seq))
                .from(bom)
                .join(item).on(item.id.eq(bom.parentItemId))
                .where(bom.childItemId.eq(childItemId)
                        .and(bom.active.isTrue())
                        .and(item.deleted.isFalse()))
                .orderBy(bom.parentItemId.asc())
                .fetch();
    }
}
