package com.madp.domain.demand.infrastructure.persistence;

import com.madp.domain.demand.domain.entity.DemandPlan;
import com.madp.domain.demand.domain.entity.QDemandPlan;
import com.madp.domain.demand.domain.repository.DemandPlanQueryRepository;
import com.madp.domain.demand.domain.vo.DemandPlanSearchCondition;
import com.querydsl.core.BooleanBuilder;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 수요계획 동적 조회 — Querydsl.
 *
 * <p>정렬은 {@code yearMonth} 내림차순 + ID 내림차순이다. 최근 계획이 먼저 보여야 하고,
 * ID를 2차 정렬로 두어야 같은 월 안에서 순서가 안정적이다 — 없으면 페이지를 넘길 때
 * 같은 행이 두 번 나오거나 빠질 수 있다.
 */
@Repository
public class DemandPlanQueryRepositoryImpl implements DemandPlanQueryRepository {

    private static final QDemandPlan demandPlan = QDemandPlan.demandPlan;

    private final JPAQueryFactory queryFactory;

    public DemandPlanQueryRepositoryImpl(JPAQueryFactory queryFactory) {
        this.queryFactory = queryFactory;
    }

    @Override
    public List<DemandPlan> search(DemandPlanSearchCondition condition, long offset, int limit) {
        return queryFactory
                .selectFrom(demandPlan)
                .where(where(condition))
                .orderBy(demandPlan.yearMonth.desc(), demandPlan.id.desc())
                .offset(offset)
                .limit(limit)
                .fetch();
    }

    @Override
    public long countBy(DemandPlanSearchCondition condition) {
        Long total = queryFactory
                .select(demandPlan.count())
                .from(demandPlan)
                .where(where(condition))
                .fetchOne();
        return total == null ? 0L : total;
    }

    private BooleanBuilder where(DemandPlanSearchCondition condition) {
        BooleanBuilder builder = new BooleanBuilder();
        if (condition != null) {
            builder.and(channelEq(condition))
                    .and(itemEq(condition))
                    .and(yearMonthEq(condition))
                    .and(statusEq(condition));
        }
        return builder;
    }

    private BooleanExpression channelEq(DemandPlanSearchCondition condition) {
        return condition.salesChannelId() == null
                ? null : demandPlan.salesChannelId.eq(condition.salesChannelId());
    }

    private BooleanExpression itemEq(DemandPlanSearchCondition condition) {
        return condition.itemId() == null ? null : demandPlan.itemId.eq(condition.itemId());
    }

    private BooleanExpression yearMonthEq(DemandPlanSearchCondition condition) {
        return condition.yearMonth() == null
                ? null : demandPlan.yearMonth.eq(condition.yearMonth());
    }

    private BooleanExpression statusEq(DemandPlanSearchCondition condition) {
        return condition.status() == null ? null : demandPlan.status.eq(condition.status());
    }
}
