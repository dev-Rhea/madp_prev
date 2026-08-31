package com.madp.domain.production.infrastructure.persistence;

import com.madp.domain.production.domain.entity.ProductionOrder;
import com.madp.domain.production.domain.entity.QProductionOrder;
import com.madp.domain.production.domain.repository.ProductionOrderRepository;
import com.madp.domain.production.domain.vo.ProductionOrderCursor;
import com.madp.domain.production.domain.vo.ProductionOrderSearchCondition;
import com.querydsl.core.BooleanBuilder;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 생산순서 저장소 구현.
 *
 * <p>bulk insert는 {@link ProductionOrderJpaRepository}에 맡긴다. MRP 결과와 달리
 * <b>이 행들은 나중에 수정된다</b> — 순번 조정과 상태 변경이 일어나므로 영속성
 * 컨텍스트의 더티 체킹이 실제로 쓰인다. 한 번 쓰고 마는 데이터가 아니다.
 *
 * <p>규모도 다르다. 하루 480대 × 라인 수는 MRP 결과 50만 행과 자릿수가 다르다.
 */
@Repository
@Transactional(readOnly = true)
public class ProductionOrderQueryDsl implements ProductionOrderRepository {

    private static final QProductionOrder order = QProductionOrder.productionOrder;

    private final ProductionOrderJpaRepository jpa;
    private final JPAQueryFactory queryFactory;

    public ProductionOrderQueryDsl(ProductionOrderJpaRepository jpa,
                                   JPAQueryFactory queryFactory) {
        this.jpa = jpa;
        this.queryFactory = queryFactory;
    }

    @Override
    @Transactional
    public List<ProductionOrder> saveAll(List<ProductionOrder> orders) {
        return jpa.saveAll(orders);
    }

    @Override
    @Transactional
    public ProductionOrder save(ProductionOrder value) {
        return jpa.save(value);
    }

    @Override
    public Optional<ProductionOrder> findById(Long productionOrderId) {
        return jpa.findById(productionOrderId);
    }

    @Override
    public List<ProductionOrder> search(ProductionOrderSearchCondition condition,
                                        ProductionOrderCursor cursor, int limit) {
        return queryFactory.selectFrom(order)
                .where(filter(condition), after(cursor))
                .orderBy(order.sequenceNo.asc(), order.id.asc())
                .limit(limit)
                .fetch();
    }

    /**
     * 커서 이후의 행.
     *
     * <p>{@code (sequence_no, production_order_id) > (?, ?)}를 풀어 쓴 형태다.
     * 순번은 라인·일자 안에서만 유일하므로, 라인을 지정하지 않은 조회에서는 서로 다른
     * 라인의 같은 순번이 함께 나온다. PK를 동점 기준으로 붙여야 순서가 유일해진다.
     */
    private BooleanExpression after(ProductionOrderCursor cursor) {
        if (cursor == null) {
            return null;
        }
        return order.sequenceNo.gt(cursor.sequenceNo())
                .or(order.sequenceNo.eq(cursor.sequenceNo())
                        .and(order.id.gt(cursor.productionOrderId())));
    }

    @Override
    public long count(ProductionOrderSearchCondition condition) {
        Long total = queryFactory.select(order.count())
                .from(order)
                .where(filter(condition))
                .fetchOne();
        return total == null ? 0L : total;
    }

    @Override
    public List<ProductionOrder> findByLineAndDate(Long lineId, LocalDate planDate) {
        return queryFactory.selectFrom(order)
                .where(order.lineId.eq(lineId), order.planDate.eq(planDate))
                .orderBy(order.sequenceNo.asc())
                .fetch();
    }

    @Override
    public boolean existsByProductionPlanIds(List<Long> productionPlanIds) {
        if (productionPlanIds.isEmpty()) {
            return false;
        }
        Integer found = queryFactory.selectOne()
                .from(order)
                .where(order.productionPlanId.in(productionPlanIds))
                .fetchFirst();
        return found != null;
    }

    @Override
    @Transactional
    public int deleteByLineAndDate(Long lineId, LocalDate planDate) {
        return (int) queryFactory.delete(order)
                .where(order.lineId.eq(lineId), order.planDate.eq(planDate))
                .execute();
    }

    private BooleanBuilder filter(ProductionOrderSearchCondition condition) {
        BooleanBuilder builder = new BooleanBuilder()
                .and(order.planDate.eq(condition.planDate()));

        if (condition.lineId() != null) {
            builder.and(order.lineId.eq(condition.lineId()));
        }
        if (condition.plantId() != null) {
            builder.and(order.plantId.eq(condition.plantId()));
        }
        if (condition.status() != null) {
            builder.and(order.status.eq(condition.status()));
        }
        return builder;
    }
}
