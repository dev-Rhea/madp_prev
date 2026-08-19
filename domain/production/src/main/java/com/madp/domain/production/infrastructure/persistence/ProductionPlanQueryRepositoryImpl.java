package com.madp.domain.production.infrastructure.persistence;

import com.madp.domain.production.domain.entity.ProductionPlan;
import com.madp.domain.production.domain.entity.QProductionPlan;
import com.madp.domain.production.domain.repository.ProductionPlanQueryRepository;
import com.madp.domain.production.domain.vo.ProductionPlanSearchCondition;
import com.querydsl.core.BooleanBuilder;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 생산계획 동적 조회 — Querydsl.
 *
 * <p>{@code from}/{@code to}는 한쪽만 와도 동작한다. 둘 다 있으면 between,
 * 하나만 있으면 그 방향 비교다 — "9월 이후 전체"처럼 열린 구간 조회가 실무에서 흔하다.
 */
@Repository
public class ProductionPlanQueryRepositoryImpl implements ProductionPlanQueryRepository {

    private static final QProductionPlan plan = QProductionPlan.productionPlan;

    private final JPAQueryFactory queryFactory;

    public ProductionPlanQueryRepositoryImpl(JPAQueryFactory queryFactory) {
        this.queryFactory = queryFactory;
    }

    @Override
    public List<ProductionPlan> search(ProductionPlanSearchCondition condition,
                                       long offset, int limit) {
        return queryFactory
                .selectFrom(plan)
                .where(where(condition))
                .orderBy(plan.planDate.asc(), plan.id.asc())
                .offset(offset)
                .limit(limit)
                .fetch();
    }

    @Override
    public long countBy(ProductionPlanSearchCondition condition) {
        Long total = queryFactory
                .select(plan.count())
                .from(plan)
                .where(where(condition))
                .fetchOne();
        return total == null ? 0L : total;
    }

    private BooleanBuilder where(ProductionPlanSearchCondition condition) {
        BooleanBuilder builder = new BooleanBuilder();
        if (condition != null) {
            builder.and(plantEq(condition))
                    .and(lineEq(condition))
                    .and(dateGoe(condition))
                    .and(dateLoe(condition))
                    .and(statusEq(condition));
        }
        return builder;
    }

    private BooleanExpression plantEq(ProductionPlanSearchCondition c) {
        return c.plantId() == null ? null : plan.plantId.eq(c.plantId());
    }

    private BooleanExpression lineEq(ProductionPlanSearchCondition c) {
        return c.lineId() == null ? null : plan.lineId.eq(c.lineId());
    }

    private BooleanExpression dateGoe(ProductionPlanSearchCondition c) {
        return c.from() == null ? null : plan.planDate.goe(c.from());
    }

    private BooleanExpression dateLoe(ProductionPlanSearchCondition c) {
        return c.to() == null ? null : plan.planDate.loe(c.to());
    }

    private BooleanExpression statusEq(ProductionPlanSearchCondition c) {
        return c.status() == null ? null : plan.status.eq(c.status());
    }
}
