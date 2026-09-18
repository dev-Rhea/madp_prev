package com.madp.domain.scm.infrastructure.readmodel;

import com.madp.common.api.dto.SnapshotDigest;
import com.madp.common.event.BomSnapshotEvent;
import com.madp.common.event.CalendarSnapshotEvent;
import com.madp.common.event.ItemSnapshotEvent;
import com.madp.common.event.ProductionPlanSnapshotEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/**
 * scm Read-Model({@code rm_*}) 쓰기와 요약. <b>쓰기는 {@link ReadModelProjector}만 부른다.</b>
 *
 * <p>JPA 엔티티를 두지 않는다. Read-Model은 스냅샷을 통째로 덮어쓰는 테이블이라 변경 감지가
 * 할 일이 없고, 엔티티가 생기면 누군가 저장소를 주입해 직접 고치는 길이 열린다.
 */
@Repository
public class ReadModelStore {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public ReadModelStore(JdbcTemplate jdbc, Clock clock) {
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

    /** 반영된 캘린더 월 스냅샷 버전. aggregateId는 {@link CalendarSnapshotEvent#aggregateIdOf}. */
    public Long calendarVersion(long aggregateId) {
        return jdbc.query("SELECT version FROM scm_db.rm_calendar_snapshot WHERE aggregate_id = ?",
                rs -> rs.next() ? rs.getLong(1) : null, aggregateId);
    }

    /** 반영된 생산계획 버전. */
    public Long planVersion(long productionPlanId) {
        return jdbc.query("SELECT version FROM scm_db.rm_production_plan WHERE production_plan_id = ?",
                rs -> rs.next() ? rs.getLong(1) : null, productionPlanId);
    }

    /** 공장의 그 달을 지우고 스냅샷으로 다시 넣는다. 스냅샷에 없는 날은 미등록으로 남는다. */
    public void replaceCalendarMonth(CalendarSnapshotEvent snapshot) {
        YearMonth month = YearMonth.parse(snapshot.yearMonth());
        long plant = snapshot.plantId();
        jdbc.update("""
                DELETE FROM scm_db.rm_calendar_day
                WHERE plant_id = ? AND calendar_date BETWEEN ? AND ?
                """, plant, Date.valueOf(month.atDay(1)), Date.valueOf(month.atEndOfMonth()));
        jdbc.batchUpdate("""
                        INSERT INTO scm_db.rm_calendar_day (plant_id, calendar_date, is_working_day)
                        VALUES (?, ?, ?)
                        """,
                snapshot.days(), 500, (ps, day) -> {
                    ps.setLong(1, plant);
                    ps.setDate(2, Date.valueOf(day.date()));
                    ps.setBoolean(3, day.workingDay());
                });
        jdbc.update("""
                INSERT INTO scm_db.rm_calendar_snapshot
                    (aggregate_id, plant_id, year_month, version, synced_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (aggregate_id) DO UPDATE SET
                    version = EXCLUDED.version, synced_at = EXCLUDED.synced_at
                """, snapshot.aggregateId(), plant, snapshot.yearMonth(), snapshot.version(), now());
    }

    public void upsertPlan(ProductionPlanSnapshotEvent plan) {
        jdbc.update("""
                INSERT INTO scm_db.rm_production_plan (
                    production_plan_id, version, plant_id, line_id, item_id, variant_id,
                    plan_date, planned_qty, synced_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (production_plan_id) DO UPDATE SET
                    version     = EXCLUDED.version,
                    plant_id    = EXCLUDED.plant_id,
                    line_id     = EXCLUDED.line_id,
                    item_id     = EXCLUDED.item_id,
                    variant_id  = EXCLUDED.variant_id,
                    plan_date   = EXCLUDED.plan_date,
                    planned_qty = EXCLUDED.planned_qty,
                    synced_at   = EXCLUDED.synced_at
                """,
                plan.productionPlanId(), plan.version(), plan.plantId(), plan.lineId(),
                plan.itemId(), plan.variantId(), Date.valueOf(plan.planDate()),
                plan.plannedQty(), now());
    }

    /**
     * 대조용 요약. <b>발행 측({@code MasterSnapshotQuery} · {@code ProductionSnapshotQuery})과 식이
     * 글자 그대로 같다</b> — 테이블과 필터만 다르다. Read-Model에는 발행 측의 필터가 이미
     * 적용된 행만 있으므로(활성 BOM, 확정 계획) 여기에는 필터가 없다.
     */
    public List<SnapshotDigest> digest() {
        return List.of(
                digestOf("item", """
                        SELECT count(*), md5(coalesce(string_agg(concat_ws('|', item_id, version,
                               is_deleted, item_code, item_type, lead_time_days, lot_sizing_policy,
                               lot_size, poq_periods, moq, rounding_value, safety_stock, setup_group),
                               ',' ORDER BY item_id), ''))
                        FROM scm_db.rm_item
                        """),
                digestOf("bom", """
                        SELECT count(*), md5(coalesce(string_agg(concat_ws('|', parent_item_id,
                               child_item_id, qty_per_unit, scrap_rate, seq),
                               ',' ORDER BY parent_item_id, child_item_id), ''))
                        FROM scm_db.rm_bom
                        """),
                digestOf("calendar", """
                        SELECT count(*), md5(coalesce(string_agg(concat_ws('|', plant_id,
                               calendar_date, is_working_day),
                               ',' ORDER BY plant_id, calendar_date), ''))
                        FROM scm_db.rm_calendar_day
                        """),
                digestOf("production_plan", """
                        SELECT count(*), md5(coalesce(string_agg(concat_ws('|', production_plan_id,
                               version, plant_id, line_id, item_id, variant_id, plan_date,
                               planned_qty), ',' ORDER BY production_plan_id), ''))
                        FROM scm_db.rm_production_plan
                        """));
    }

    private SnapshotDigest digestOf(String kind, String sql) {
        return jdbc.queryForObject(sql,
                (rs, n) -> new SnapshotDigest(kind, rs.getLong(1), rs.getString(2)));
    }

    /** 적재 상태. 재동기화가 끝났는지, 스위치를 켜도 되는지 보는 데 쓴다. */
    public Map<String, Object> counts() {
        return jdbc.queryForMap("""
                SELECT (SELECT count(*) FROM scm_db.rm_item WHERE NOT is_deleted) AS items,
                       (SELECT count(*) FROM scm_db.rm_item WHERE is_deleted)     AS deleted_items,
                       (SELECT count(*) FROM scm_db.rm_bom_snapshot)             AS bom_parents,
                       (SELECT count(*) FROM scm_db.rm_bom)                      AS bom_rows,
                       (SELECT count(*) FROM scm_db.rm_calendar_day)             AS calendar_days,
                       (SELECT count(*) FROM scm_db.rm_production_plan)          AS production_plans,
                       (SELECT max(synced_at) FROM scm_db.rm_item)               AS last_item_sync
                """);
    }

    /**
     * Read-Model을 비운다 — 재구축({@code /resync?rebuild=true}) 전용.
     *
     * <p>재발행은 원천에 <b>있는</b> 행만 다시 보낸다. 원천에서 이벤트 없이 사라진 행(SQL로
     * 지운 시드 등)은 Read-Model에 고아로 남고 재발행으로는 지워지지 않는다. 대조가 그것을 잡으면
     * 비우고 다시 채운다. 처리 기록도 비운다 — 남겨 두면 재발행된 이벤트가 새 ID라 상관없지만,
     * 같은 이벤트가 브로커에서 재전달될 때 반영되지 않는다.
     *
     * <p>비운 뒤 다시 찰 때까지 이 Read-Model을 읽는 요청은 빈 결과를 본다. 운영 작업이다.
     */
    public void clear() {
        jdbc.execute("TRUNCATE scm_db.rm_item, scm_db.rm_bom, scm_db.rm_bom_snapshot, scm_db.rm_calendar_day, scm_db.rm_calendar_snapshot, scm_db.rm_production_plan, scm_db.processed_event");
    }

    private Timestamp now() {
        return Timestamp.from(Instant.now(clock));
    }
}
