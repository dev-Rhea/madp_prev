package com.madp.domain.production.infrastructure.readmodel;

import com.madp.common.api.dto.SnapshotDigest;
import com.madp.common.event.CalendarSnapshotEvent;
import com.madp.common.event.ItemSnapshotEvent;
import com.madp.common.event.LineSnapshotEvent;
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
 * production Read-Model({@code production_db.rm_*}) 쓰기와 요약.
 * <b>쓰기는 {@link ProductionReadModelProjector}만 부른다.</b>
 *
 * <p>scm의 {@code ReadModelStore}와 같은 SQL을 스키마만 바꿔 쓴다. 서비스마다 자기 Read-Model을
 * 가지므로 코드가 겹친다 — 공통 모듈로 올리면 그 모듈이 포트·예외 모듈까지 알게 된다.
 * 겹침의 위험은 요약 식이 갈라지는 것이고, 대조({@code /reconcile})가 그것을 잡는다.
 */
@Repository
public class ProductionReadModelStore {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public ProductionReadModelStore(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public Long itemVersion(long itemId) {
        return jdbc.query("SELECT version FROM production_db.rm_item WHERE item_id = ?",
                rs -> rs.next() ? rs.getLong(1) : null, itemId);
    }

    public Long lineVersion(long lineId) {
        return jdbc.query("SELECT version FROM production_db.rm_line WHERE line_id = ?",
                rs -> rs.next() ? rs.getLong(1) : null, lineId);
    }

    public Long calendarVersion(long aggregateId) {
        return jdbc.query(
                "SELECT version FROM production_db.rm_calendar_snapshot WHERE aggregate_id = ?",
                rs -> rs.next() ? rs.getLong(1) : null, aggregateId);
    }

    public void upsertItem(ItemSnapshotEvent item) {
        jdbc.update("""
                INSERT INTO production_db.rm_item (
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

    public void upsertLine(LineSnapshotEvent line) {
        jdbc.update("""
                INSERT INTO production_db.rm_line (
                    line_id, version, plant_id, line_code, name, daily_capacity, setup_group,
                    is_active, synced_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (line_id) DO UPDATE SET
                    version        = EXCLUDED.version,
                    plant_id       = EXCLUDED.plant_id,
                    line_code      = EXCLUDED.line_code,
                    name           = EXCLUDED.name,
                    daily_capacity = EXCLUDED.daily_capacity,
                    setup_group    = EXCLUDED.setup_group,
                    is_active      = EXCLUDED.is_active,
                    synced_at      = EXCLUDED.synced_at
                """,
                line.lineId(), line.version(), line.plantId(), line.lineCode(), line.name(),
                line.dailyCapacity(), line.setupGroup(), line.active(), now());
    }

    /** 공장의 그 달을 지우고 스냅샷으로 다시 넣는다. 스냅샷에 없는 날은 미등록으로 남는다. */
    public void replaceCalendarMonth(CalendarSnapshotEvent snapshot) {
        YearMonth month = YearMonth.parse(snapshot.yearMonth());
        long plant = snapshot.plantId();
        jdbc.update("""
                DELETE FROM production_db.rm_calendar_day
                WHERE plant_id = ? AND calendar_date BETWEEN ? AND ?
                """, plant, Date.valueOf(month.atDay(1)), Date.valueOf(month.atEndOfMonth()));
        jdbc.batchUpdate("""
                        INSERT INTO production_db.rm_calendar_day
                            (plant_id, calendar_date, is_working_day)
                        VALUES (?, ?, ?)
                        """,
                snapshot.days(), 500, (ps, day) -> {
                    ps.setLong(1, plant);
                    ps.setDate(2, Date.valueOf(day.date()));
                    ps.setBoolean(3, day.workingDay());
                });
        jdbc.update("""
                INSERT INTO production_db.rm_calendar_snapshot
                    (aggregate_id, plant_id, year_month, version, synced_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (aggregate_id) DO UPDATE SET
                    version = EXCLUDED.version, synced_at = EXCLUDED.synced_at
                """, snapshot.aggregateId(), plant, snapshot.yearMonth(), snapshot.version(), now());
    }

    /**
     * 대조용 요약. <b>master의 {@code MasterSnapshotQuery.digest()}와 식이 글자 그대로 같다</b> —
     * 테이블만 다르다.
     */
    public List<SnapshotDigest> digest() {
        return List.of(
                digestOf("item", """
                        SELECT count(*), md5(coalesce(string_agg(concat_ws('|', item_id, version,
                               is_deleted, item_code, item_type, lead_time_days, lot_sizing_policy,
                               lot_size, poq_periods, moq, rounding_value, safety_stock, setup_group),
                               ',' ORDER BY item_id), ''))
                        FROM production_db.rm_item
                        """),
                digestOf("calendar", """
                        SELECT count(*), md5(coalesce(string_agg(concat_ws('|', plant_id,
                               calendar_date, is_working_day),
                               ',' ORDER BY plant_id, calendar_date), ''))
                        FROM production_db.rm_calendar_day
                        """),
                digestOf("line", """
                        SELECT count(*), md5(coalesce(string_agg(concat_ws('|', line_id, plant_id,
                               line_code, name, daily_capacity, setup_group, is_active),
                               ',' ORDER BY line_id), ''))
                        FROM production_db.rm_line
                        """));
    }

    public Map<String, Object> counts() {
        return jdbc.queryForMap("""
                SELECT (SELECT count(*) FROM production_db.rm_item WHERE NOT is_deleted) AS items,
                       (SELECT count(*) FROM production_db.rm_line)                  AS lines,
                       (SELECT count(*) FROM production_db.rm_calendar_day)          AS calendar_days
                """);
    }

    private SnapshotDigest digestOf(String kind, String sql) {
        return jdbc.queryForObject(sql,
                (rs, n) -> new SnapshotDigest(kind, rs.getLong(1), rs.getString(2)));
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
        jdbc.execute("TRUNCATE production_db.rm_item, production_db.rm_line, production_db.rm_calendar_day, production_db.rm_calendar_snapshot, production_db.processed_event");
    }

    private Timestamp now() {
        return Timestamp.from(Instant.now(clock));
    }
}
