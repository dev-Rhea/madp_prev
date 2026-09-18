package com.madp.domain.production.infrastructure.readmodel;

import com.madp.common.api.ItemQueryPort;
import com.madp.common.api.dto.ItemInfo;
import com.madp.common.api.dto.LotSizingPolicy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.SqlArrayValue;

import java.util.List;
import java.util.Optional;

/**
 * {@link ItemQueryPort}의 Read-Model 구현. master의 {@code ItemQueryAdapter}와 같은 답을 낸다.
 *
 * <ul>
 *   <li>삭제된 품목은 없는 것으로 본다 — master 저장소 계약과 같다</li>
 *   <li>여러 건 조회는 {@code = ANY(?)} 배열 파라미터 하나로 보낸다. {@code IN}에 10만 개를
 *       펼치면 바인드 파라미터 상한(65,535)에 걸려 master는 1만 개씩 끊어 보낸다 — 배열은
 *       파라미터가 하나라 끊을 필요가 없다</li>
 * </ul>
 *
 * <p>빈이 아니다. {@code ProductionMasterDataConfig}가 설정에 따라 이것과 master 구현 중 하나를
 * production에 넘긴다. scm의 같은 이름 클래스와 스키마만 다르다 — 서비스마다 자기 Read-Model을 읽는다.
 */
public class ReadModelItemQueryAdapter implements ItemQueryPort {

    private static final String COLUMNS = """
            item_id, item_code, name, item_type, unit, plant_id, lead_time_days,
            lot_sizing_policy, lot_size, poq_periods, moq, rounding_value, safety_stock,
            setup_group, is_deleted
            """;

    private static final RowMapper<ItemInfo> ROW = (rs, n) -> {
        String policy = rs.getString("lot_sizing_policy");
        return new ItemInfo(
                rs.getLong("item_id"),
                rs.getString("item_code"),
                rs.getString("name"),
                rs.getString("item_type"),
                rs.getString("unit"),
                rs.getObject("plant_id", Long.class),
                rs.getObject("lead_time_days", Integer.class),
                policy == null ? null : LotSizingPolicy.valueOf(policy),
                rs.getBigDecimal("lot_size"),
                rs.getObject("poq_periods", Integer.class),
                rs.getBigDecimal("moq"),
                rs.getBigDecimal("rounding_value"),
                rs.getBigDecimal("safety_stock"),
                rs.getString("setup_group"),
                rs.getBoolean("is_deleted"));
    };

    private final JdbcTemplate jdbc;

    public ReadModelItemQueryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<ItemInfo> findById(long itemId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM production_db.rm_item"
                        + " WHERE item_id = ? AND NOT is_deleted", ROW, itemId)
                .stream().findFirst();
    }

    @Override
    public List<ItemInfo> findAllByIds(List<Long> itemIds) {
        if (itemIds == null || itemIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("SELECT " + COLUMNS + " FROM production_db.rm_item"
                        + " WHERE item_id = ANY(?) AND NOT is_deleted",
                ROW, new SqlArrayValue("bigint", itemIds.toArray()));
    }

    @Override
    public boolean exists(long itemId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM production_db.rm_item WHERE item_id = ? AND NOT is_deleted)",
                Boolean.class, itemId));
    }
}
