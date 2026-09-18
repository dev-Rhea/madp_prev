package com.madp.domain.scm.infrastructure.readmodel;

import com.madp.common.api.BomQueryPort;
import com.madp.common.api.dto.BomComponent;
import com.madp.common.api.dto.BomEdge;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * {@link BomQueryPort}의 Read-Model 구현. master의 {@code BomQueryAdapter}와 같은 답을 낸다.
 *
 * <p>{@code rm_bom}에는 활성 행만 들어 있으므로 활성 조건이 없다. 정렬은 master와 같은
 * (상위, seq) 순에 하위 ID를 동점 기준으로 붙인다.
 *
 * <p>빈이 아니다. {@code ScmUpstreamDataConfig}가 설정에 따라 넘긴다.
 */
public class ReadModelBomQueryAdapter implements BomQueryPort {

    private final JdbcTemplate jdbc;

    public ReadModelBomQueryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<BomEdge> findAllActiveEdges() {
        return jdbc.query("SELECT parent_item_id, child_item_id FROM scm_db.rm_bom",
                (rs, n) -> new BomEdge(rs.getLong(1), rs.getLong(2)));
    }

    @Override
    public List<BomComponent> findAllComponents() {
        return jdbc.query("""
                        SELECT parent_item_id, child_item_id, qty_per_unit, scrap_rate
                        FROM scm_db.rm_bom
                        ORDER BY parent_item_id, seq, child_item_id
                        """,
                (rs, n) -> new BomComponent(rs.getLong(1), rs.getLong(2),
                        rs.getBigDecimal(3), rs.getBigDecimal(4)));
    }

    @Override
    public List<Long> findAllItemIdsInBom() {
        Set<Long> ids = new LinkedHashSet<>(jdbc.queryForList(
                "SELECT parent_item_id FROM scm_db.rm_bom", Long.class));
        ids.addAll(jdbc.queryForList("SELECT child_item_id FROM scm_db.rm_bom", Long.class));
        return List.copyOf(ids);
    }
}
