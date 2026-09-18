package com.madp.domain.scm.infrastructure.readmodel;

import com.madp.common.event.BomSnapshotEvent;
import com.madp.common.event.ItemSnapshotEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;

/**
 * {@code rm_item} · {@code rm_bom} 쓰기. <b>쓰기는 {@link MasterReadModelProjector}만 부른다.</b>
 *
 * <p>JPA 엔티티를 두지 않는다. Read-Model은 스냅샷을 통째로 덮어쓰는 테이블이라 변경 감지가
 * 할 일이 없고, 엔티티가 생기면 누군가 저장소를 주입해 직접 고치는 길이 열린다.
 */
@Repository
public class MasterReadModelStore {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public MasterReadModelStore(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 반영된 품목 버전. 한 번도 반영한 적 없으면 null. */
    public Long itemVersion(long itemId) {
        return jdbc.query("SELECT version FROM scm_db.rm_item WHERE item_id = ?",
                rs -> rs.next() ? rs.getLong(1) : null, itemId);
    }

    /** 반영된 BOM 스냅샷 버전. 한 번도 반영한 적 없으면 null. */
    public Long bomVersion(long parentItemId) {
        return jdbc.query("SELECT version FROM scm_db.rm_bom_snapshot WHERE parent_item_id = ?",
                rs -> rs.next() ? rs.getLong(1) : null, parentItemId);
    }

    public void upsertItem(ItemSnapshotEvent item) {
        jdbc.update("""
                INSERT INTO scm_db.rm_item (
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

    /** 상위 품목의 구성품을 지우고 스냅샷으로 다시 넣는다. diff를 계산하지 않는다. */
    public void replaceBom(BomSnapshotEvent snapshot) {
        long parent = snapshot.parentItemId();
        jdbc.update("DELETE FROM scm_db.rm_bom WHERE parent_item_id = ?", parent);
        jdbc.batchUpdate("""
                        INSERT INTO scm_db.rm_bom
                            (parent_item_id, child_item_id, qty_per_unit, scrap_rate, seq)
                        VALUES (?, ?, ?, ?, ?)
                        """,
                snapshot.components(), 500, (ps, component) -> {
                    ps.setLong(1, parent);
                    ps.setLong(2, component.childItemId());
                    ps.setBigDecimal(3, component.qtyPerUnit());
                    ps.setBigDecimal(4, component.scrapRate());
                    ps.setInt(5, component.seq());
                });
        jdbc.update("""
                INSERT INTO scm_db.rm_bom_snapshot (parent_item_id, version, synced_at)
                VALUES (?, ?, ?)
                ON CONFLICT (parent_item_id) DO UPDATE SET
                    version = EXCLUDED.version, synced_at = EXCLUDED.synced_at
                """, parent, snapshot.version(), now());
    }

    /** 적재 상태. 재동기화가 끝났는지, 스위치를 켜도 되는지 보는 데 쓴다. */
    public Map<String, Object> counts() {
        return jdbc.queryForMap("""
                SELECT (SELECT count(*) FROM scm_db.rm_item WHERE NOT is_deleted) AS items,
                       (SELECT count(*) FROM scm_db.rm_item WHERE is_deleted)     AS deleted_items,
                       (SELECT count(*) FROM scm_db.rm_bom_snapshot)             AS bom_parents,
                       (SELECT count(*) FROM scm_db.rm_bom)                      AS bom_rows,
                       (SELECT max(synced_at) FROM scm_db.rm_item)               AS last_item_sync
                """);
    }

    private Timestamp now() {
        return Timestamp.from(Instant.now(clock));
    }
}
