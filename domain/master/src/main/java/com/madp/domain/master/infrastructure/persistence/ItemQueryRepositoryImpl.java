package com.madp.domain.master.infrastructure.persistence;

import com.madp.domain.master.domain.entity.Item;
import com.madp.domain.master.domain.entity.QItem;
import com.madp.domain.master.domain.repository.ItemQueryRepository;
import com.madp.domain.master.domain.vo.ItemSearchCondition;
import com.querydsl.core.BooleanBuilder;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 품목 동적 조회 — Querydsl.
 *
 * <p><b>null 조건은 {@code BooleanBuilder}가 알아서 무시한다.</b> Querydsl에서 {@code where}에
 * null을 넘기면 그 조건이 빠지므로, if 분기를 쌓지 않고 표현식을 반환하는 메서드로 나눈다.
 * 조건이 늘어도 코드가 선형으로만 늘어난다.
 *
 * <p><b>삭제 조건을 기본으로 깐다.</b> 논리 삭제를 쓰는 이상 이걸 빼먹으면 삭제된 품목이
 * 목록에 섞여 나온다. 조건 조립의 시작점을 고정해 실수를 막는다.
 */
@Repository
public class ItemQueryRepositoryImpl implements ItemQueryRepository {

    private static final QItem item = QItem.item;

    private final JPAQueryFactory queryFactory;

    public ItemQueryRepositoryImpl(JPAQueryFactory queryFactory) {
        this.queryFactory = queryFactory;
    }

    @Override
    public List<Item> search(ItemSearchCondition condition, long offset, int limit) {
        return queryFactory
                .selectFrom(item)
                .where(baseWhere(condition))
                .orderBy(item.id.desc())
                .offset(offset)
                .limit(limit)
                .fetch();
    }

    @Override
    public long countBy(ItemSearchCondition condition) {
        Long total = queryFactory
                .select(item.count())
                .from(item)
                .where(baseWhere(condition))
                .fetchOne();
        return total == null ? 0L : total;
    }

    private BooleanBuilder baseWhere(ItemSearchCondition condition) {
        BooleanBuilder builder = new BooleanBuilder(item.deleted.isFalse());
        if (condition != null) {
            builder.and(itemTypeEq(condition))
                    .and(plantIdEq(condition))
                    .and(keywordContains(condition));
        }
        return builder;
    }

    private BooleanExpression itemTypeEq(ItemSearchCondition condition) {
        return condition.itemType() == null ? null : item.itemType.eq(condition.itemType());
    }

    private BooleanExpression plantIdEq(ItemSearchCondition condition) {
        return condition.plantId() == null ? null : item.plantId.eq(condition.plantId());
    }

    /** 코드 또는 이름 부분 일치. */
    private BooleanExpression keywordContains(ItemSearchCondition condition) {
        if (!condition.hasKeyword()) {
            return null;
        }
        String keyword = condition.keyword().trim();
        return item.itemCode.containsIgnoreCase(keyword)
                .or(item.name.containsIgnoreCase(keyword));
    }
}
