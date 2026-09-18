package com.madp.domain.scm.infrastructure.readmodel;

import com.madp.common.api.ProductionPlanQueryPort;
import com.madp.common.api.dto.ProductionPlanInfo;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * {@link ProductionPlanQueryPort}의 Read-Model 구현.
 *
 * <p>{@code findConfirmedBetween}은 production의 구현과 같은 답을 낸다 — 같은 구간 조건
 * (양끝 포함), 같은 정렬(계획일, ID), 같은 상한.
 *
 * <h2>{@code findById}는 다르다</h2>
 * Read-Model에는 확정된 계획만 있다. DRAFT 계획 ID로 MRP를 요청하면 production 구현은
 * "미확정"(ERR_SC_061)으로, 이쪽은 "없음"(ERR_SC_060)으로 거부된다. 둘 다 거부이고
 * MRP가 도는 경우는 같다. scm에게 DRAFT는 발행되지 않는 — 존재하지 않는 — 계획이다.
 *
 * <p>빈이 아니다. {@code ScmUpstreamDataConfig}가 설정에 따라 넘긴다.
 */
public class ReadModelProductionPlanQueryAdapter implements ProductionPlanQueryPort {

    /** production 구현과 같은 상한. 넘으면 기간을 나눠 돌려야 한다. */
    private static final int MAX_PLANS_PER_RUN = 100_000;

    private static final String COLUMNS = """
            production_plan_id, plant_id, line_id, item_id, variant_id, plan_date, planned_qty
            """;

    private static final RowMapper<ProductionPlanInfo> ROW = (rs, n) -> new ProductionPlanInfo(
            rs.getLong("production_plan_id"),
            rs.getLong("plant_id"),
            rs.getObject("line_id", Long.class),
            rs.getLong("item_id"),
            rs.getObject("variant_id", Long.class),
            rs.getDate("plan_date").toLocalDate(),
            rs.getBigDecimal("planned_qty"),
            true);

    private final JdbcTemplate jdbc;

    public ReadModelProductionPlanQueryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<ProductionPlanInfo> findById(long productionPlanId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM scm_db.rm_production_plan"
                        + " WHERE production_plan_id = ?", ROW, productionPlanId)
                .stream().findFirst();
    }

    @Override
    public List<ProductionPlanInfo> findConfirmedBetween(long plantId, LocalDate from,
                                                         LocalDate to) {
        Long total = jdbc.queryForObject("""
                        SELECT count(*) FROM scm_db.rm_production_plan
                        WHERE plant_id = ? AND plan_date BETWEEN ? AND ?
                        """,
                Long.class, plantId, Date.valueOf(from), Date.valueOf(to));
        if (total != null && total > MAX_PLANS_PER_RUN) {
            throw new IllegalStateException(
                    "too many confirmed production plans for one MRP run: " + total
                            + " (limit " + MAX_PLANS_PER_RUN + ") — narrow the target period");
        }
        return jdbc.query("SELECT " + COLUMNS + " FROM scm_db.rm_production_plan"
                        + " WHERE plant_id = ? AND plan_date BETWEEN ? AND ?"
                        + " ORDER BY plan_date, production_plan_id",
                ROW, plantId, Date.valueOf(from), Date.valueOf(to));
    }
}
