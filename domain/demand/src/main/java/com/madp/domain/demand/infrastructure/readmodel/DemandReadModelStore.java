package com.madp.domain.demand.infrastructure.readmodel;

import com.madp.common.api.dto.SnapshotDigest;
import com.madp.common.event.ItemSnapshotEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * demand Read-Model({@code demand_db.rm_item}) 쓰기와 요약.
 * <b>쓰기는 {@link DemandReadModelProjector}만 부른다.</b>
 *
 * <p>scm · production의 것과 같은 SQL을 스키마만 바꿔 쓴다. 서비스마다 자기 Read-Model을
 * 가지므로 겹친다 — 겹침의 위험은 요약 식이 갈라지는 것이고, 대조({@code /reconcile})가 잡는다.
 */
@Repository
public class DemandReadModelStore {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public DemandReadModelStore(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public Long itemVersion(long itemId) {
        return jdbc.query("SELECT version FROM demand_db.rm_item WHERE item_id = ?",
                rs -> rs.next() ? rs.getLong(1) : null, itemId);
    }

    public void upsertItem(ItemSnapshotEvent item) {
        jdbc.update("""
                INSERT INTO demand_db.rm_item (
                    item_id, version, item_code, name, item_type, unit, plant_id,
                    lead_time_days, lot_sizing_policy, lot_size, poq_periods, moq,
                    rounding_value, safety_stock, setup_group, is_deleted, synced_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (item_id) DO UPDATE SET
                    version           = EXCLUDED.version,
                    item_code         = EXCLUDED.item_code,
                    name              = EXCLUDED.name,
                    item_type         = EXCLUDED.item_type,
                    unit              = EXCLUDED.unit,
                    plant_id          = EXCLUDED.plant_id,
                    lead_time_days    = EXCLUDED.lead_time_days,
                    lot_sizing_policy = EXCLUDED.lot_sizing_policy,
                    lot_size          = EXCLUDED.lot_size,
                    poq_periods       = EXCLUDED.poq_periods,
                    moq               = EXCLUDED.moq,
                    rounding_value    = EXCLUDED.rounding_value,
                    safety_stock      = EXCLUDED.safety_stock,
                    setup_group       = EXCLUDED.setup_group,
                    is_deleted        = EXCLUDED.is_deleted,
                    synced_at         = EXCLUDED.synced_at
                """,
                item.itemId(), item.version(), item.itemCode(), item.name(), item.itemType(),
                item.unit(), item.plantId(), item.leadTimeDays(), item.lotSizingPolicy(),
                item.lotSize(), item.poqPeriods(), item.moq(), item.roundingValue(),
                item.safetyStock(), item.setupGroup(), item.deleted(), now());
    }

    /**
     * 대조용 요약. <b>master의 {@code MasterSnapshotQuery.digest()}와 식이 글자 그대로 같다</b> —
     * 테이블만 다르다.
     */
    public List<SnapshotDigest> digest() {
        return List.of(digestOf("item", """
                SELECT count(*), md5(coalesce(string_agg(concat_ws('|', item_id, version,
                       is_deleted, item_code, item_type, lead_time_days, lot_sizing_policy,
                       lot_size, poq_periods, moq, rounding_value, safety_stock, setup_group),
                       ',' ORDER BY item_id), ''))
                FROM demand_db.rm_item
                """));
    }

    public Map<String, Object> counts() {
        return jdbc.queryForMap("""
                SELECT (SELECT count(*) FROM demand_db.rm_item WHERE NOT is_deleted) AS items,
                       (SELECT count(*) FROM demand_db.rm_item WHERE is_deleted)     AS deleted_items,
                       (SELECT max(synced_at) FROM demand_db.rm_item)                AS last_item_sync
                """);
    }

    /**
     * Read-Model을 비운다 — 재구축({@code /resync?rebuild=true}) 전용.
     *
     * <p>재발행은 원천에 <b>있는</b> 행만 다시 보낸다. 원천에서 이벤트 없이 사라진 행은 고아로
     * 남고 재발행으로는 지워지지 않는다. 비운 뒤 다시 찰 때까지 조회는 빈 결과를 본다.
     */
    public void clear() {
        jdbc.execute("TRUNCATE demand_db.rm_item, demand_db.processed_event");
    }

    private SnapshotDigest digestOf(String kind, String sql) {
        return jdbc.queryForObject(sql,
                (rs, n) -> new SnapshotDigest(kind, rs.getLong(1), rs.getString(2)));
    }

    private Timestamp now() {
        return Timestamp.from(Instant.now(clock));
    }
}
