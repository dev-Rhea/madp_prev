package com.madp.domain.production.infrastructure.persistence;

import com.madp.common.api.dto.SnapshotDigest;
import com.madp.domain.production.domain.entity.ProductionPlan;
import com.madp.domain.production.domain.entity.ProductionPlanStatus;
import com.madp.domain.production.domain.entity.QProductionPlan;
import com.querydsl.jpa.impl.JPAQueryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

/** 확정 생산계획 스냅샷의 원본과 대조용 요약. */
@Repository
public class ProductionSnapshotQuery {

    private static final QProductionPlan plan = QProductionPlan.productionPlan;

    private final JPAQueryFactory queryFactory;
    private final JdbcTemplate jdbc;

    public ProductionSnapshotQuery(JPAQueryFactory queryFactory, JdbcTemplate jdbc) {
        this.queryFactory = queryFactory;
        this.jdbc = jdbc;
    }

    /** 확정 계획, ID 순 한 묶음. */
    public List<ProductionPlan> confirmedAfter(long afterPlanId, int limit) {
        return queryFactory.selectFrom(plan)
                .where(plan.status.eq(ProductionPlanStatus.CONFIRMED)
                        .and(plan.id.gt(afterPlanId)))
                .orderBy(plan.id.asc())
                .limit(limit)
                .fetch();
    }

    /**
     * 대조용 요약. <b>식이 scm의 {@code ReadModelStore.digest()}와 글자 그대로 같아야 한다</b> —
     * 테이블과 필터만 다르다.
     */
    public SnapshotDigest digest() {
        return jdbc.queryForObject("""
                        SELECT count(*), md5(coalesce(string_agg(concat_ws('|', production_plan_id,
                               version, plant_id, line_id, item_id, variant_id, plan_date,
                               planned_qty), ',' ORDER BY production_plan_id), ''))
                        FROM production_db.production_plan WHERE status = 'CONFIRMED'
                        """,
                (rs, n) -> new SnapshotDigest("production_plan", rs.getLong(1), rs.getString(2)));
    }
}
