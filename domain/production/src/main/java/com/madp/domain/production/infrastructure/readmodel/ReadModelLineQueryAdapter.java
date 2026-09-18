package com.madp.domain.production.infrastructure.readmodel;

import com.madp.common.api.LineQueryPort;
import com.madp.common.api.dto.LineInfo;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;
import java.util.Optional;

/**
 * {@link LineQueryPort}의 Read-Model 구현. master의 {@code LineQueryAdapter}와 같은 답을 낸다 —
 * 단건 조회는 비활성 라인도 돌려주고, 공장별 목록은 활성 라인만 ID 순으로 준다.
 *
 * <p>빈이 아니다. {@code ProductionMasterDataConfig}가 설정에 따라 넘긴다.
 */
public class ReadModelLineQueryAdapter implements LineQueryPort {

    private static final String COLUMNS = """
            line_id, plant_id, line_code, name, daily_capacity, setup_group, is_active
            """;

    private static final RowMapper<LineInfo> ROW = (rs, n) -> new LineInfo(
            rs.getLong("line_id"),
            rs.getObject("plant_id", Long.class),
            rs.getString("line_code"),
            rs.getString("name"),
            rs.getBigDecimal("daily_capacity"),
            rs.getString("setup_group"),
            rs.getBoolean("is_active"));

    private final JdbcTemplate jdbc;

    public ReadModelLineQueryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<LineInfo> findById(long lineId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM production_db.rm_line WHERE line_id = ?",
                ROW, lineId).stream().findFirst();
    }

    @Override
    public List<LineInfo> findActiveByPlant(long plantId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM production_db.rm_line"
                + " WHERE plant_id = ? AND is_active ORDER BY line_id", ROW, plantId);
    }
}
