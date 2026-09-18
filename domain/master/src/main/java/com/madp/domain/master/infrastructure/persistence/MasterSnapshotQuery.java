package com.madp.domain.master.infrastructure.persistence;

import com.madp.common.event.BomSnapshotEvent;
import com.madp.domain.master.domain.entity.Item;
import com.madp.domain.master.domain.entity.QBom;
import com.madp.domain.master.domain.entity.QItem;
import com.querydsl.core.Tuple;
import com.querydsl.jpa.impl.JPAQueryFactory;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 스냅샷 이벤트를 만들 원본을 읽는다.
 *
 * <p><b>BOM 구성품의 기준은 {@code BomQueryPort.findAllComponents()}와 같아야 한다</b> —
 * 활성 행 전부, 하위 품목의 삭제 여부와 무관. Read-Model이 master와 다른 집합을 가지면
 * 포트를 갈아끼웠을 때 MRP 결과가 달라진다.
 */
@Repository
public class MasterSnapshotQuery {

    private static final QItem item = QItem.item;
    private static final QBom bom = QBom.bom;

    private final JPAQueryFactory queryFactory;

    public MasterSnapshotQuery(JPAQueryFactory queryFactory) {
        this.queryFactory = queryFactory;
    }

    /** ID 순으로 한 묶음. 삭제된 품목도 포함한다 — 삭제도 스냅샷으로 전해야 한다. */
    public List<Item> itemsAfter(long afterItemId, int limit) {
        return queryFactory.selectFrom(item)
                .where(item.id.gt(afterItemId))
                .orderBy(item.id.asc())
                .limit(limit)
                .fetch();
    }

    /** 활성 구성품이 있는 상위 품목 ID, 오름차순 한 묶음. */
    public List<Long> bomParentsAfter(long afterParentId, int limit) {
        return queryFactory.select(bom.parentItemId).distinct()
                .from(bom)
                .where(bom.active.isTrue().and(bom.parentItemId.gt(afterParentId)))
                .orderBy(bom.parentItemId.asc())
                .limit(limit)
                .fetch();
    }

    /**
     * 상위 품목별 활성 구성품. 구성품이 없는 상위는 빈 목록으로 들어간다.
     *
     * <p>하위 ID를 동점 기준으로 붙인다. master의 전체 조회는 {@code seq}까지만 정렬해
     * 같은 {@code seq}끼리의 순서가 정해지지 않는다 — 스냅샷에는 결정적인 순서를 싣는다.
     */
    public Map<Long, List<BomSnapshotEvent.Component>> activeComponents(
            Collection<Long> parentItemIds) {
        Map<Long, List<BomSnapshotEvent.Component>> byParent = new LinkedHashMap<>();
        parentItemIds.forEach(id -> byParent.put(id, new ArrayList<>()));
        if (parentItemIds.isEmpty()) {
            return byParent;
        }

        List<Tuple> rows = queryFactory
                .select(bom.parentItemId, bom.childItemId, bom.qtyPerUnit, bom.scrapRate, bom.seq)
                .from(bom)
                .where(bom.active.isTrue().and(bom.parentItemId.in(parentItemIds)))
                .orderBy(bom.parentItemId.asc(), bom.seq.asc(), bom.childItemId.asc())
                .fetch();

        for (Tuple row : rows) {
            byParent.get(row.get(bom.parentItemId)).add(new BomSnapshotEvent.Component(
                    row.get(bom.childItemId),
                    row.get(bom.qtyPerUnit),
                    row.get(bom.scrapRate),
                    row.get(bom.seq)));
        }
        return byParent;
    }
}
