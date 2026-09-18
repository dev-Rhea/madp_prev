package com.madp.domain.master.infrastructure.persistence;

import com.madp.common.api.dto.SnapshotDigest;
import com.madp.common.event.BomSnapshotEvent;
import com.madp.common.event.CalendarSnapshotEvent;
import com.madp.domain.master.domain.entity.Item;
import com.madp.domain.master.domain.entity.Line;
import com.madp.domain.master.domain.entity.QLine;
import com.madp.domain.master.domain.entity.QBom;
import com.madp.domain.master.domain.entity.QItem;
import com.madp.domain.master.domain.entity.QProductionCalendar;
import com.querydsl.core.Tuple;
import com.querydsl.jpa.impl.JPAQueryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 스냅샷 이벤트를 만들 원본을 읽는다.
 *
 * <p><b>BOM 구성품의 기준은 {@code BomQueryPort.findAllComponents()}와 같아야 한다</b> —
 * 활성 행 전부, 하위 품목의 삭제 여부와 무관. Read-Model이 master와 다른 집합을 가지면
 * 포트를 갈아끼웠을 때 MRP 결과가 달라진다.
 */
@Repository
public class MasterSnapshotQuery {

    private static final QItem item = QItem.item;
    private static final QBom bom = QBom.bom;
    private static final QLine line = QLine.line;
    private static final QProductionCalendar calendar = QProductionCalendar.productionCalendar;

    private final JPAQueryFactory queryFactory;
    private final JdbcTemplate jdbc;

    public MasterSnapshotQuery(JPAQueryFactory queryFactory, JdbcTemplate jdbc) {
        this.queryFactory = queryFactory;
        this.jdbc = jdbc;
    }

    /** ID 순으로 한 묶음. 삭제된 품목도 포함한다 — 삭제도 스냅샷으로 전해야 한다. */
    public List<Item> itemsAfter(long afterItemId, int limit) {
        return queryFactory.selectFrom(item)
                .where(item.id.gt(afterItemId))
                .orderBy(item.id.asc())
                .limit(limit)
                .fetch();
    }

    /** 라인 전체. 비활성 라인도 포함한다 — 비활성화도 상태다. */
    public List<Line> allLines() {
        return queryFactory.selectFrom(line).orderBy(line.id.asc()).fetch();
    }

    /** 활성 구성품이 있는 상위 품목 ID, 오름차순 한 묶음. */
    public List<Long> bomParentsAfter(long afterParentId, int limit) {
        return queryFactory.select(bom.parentItemId).distinct()
                .from(bom)
                .where(bom.active.isTrue().and(bom.parentItemId.gt(afterParentId)))
                .orderBy(bom.parentItemId.asc())
                .limit(limit)
                .fetch();
    }

    /**
     * 상위 품목별 활성 구성품. 구성품이 없는 상위는 빈 목록으로 들어간다.
     *
     * <p>하위 ID를 동점 기준으로 붙인다. master의 전체 조회는 {@code seq}까지만 정렬해
     * 같은 {@code seq}끼리의 순서가 정해지지 않는다 — 스냅샷에는 결정적인 순서를 싣는다.
     */
    public Map<Long, List<BomSnapshotEvent.Component>> activeComponents(
            Collection<Long> parentItemIds) {
        Map<Long, List<BomSnapshotEvent.Component>> byParent = new LinkedHashMap<>();
        parentItemIds.forEach(id -> byParent.put(id, new ArrayList<>()));
        if (parentItemIds.isEmpty()) {
            return byParent;
        }

        List<Tuple> rows = queryFactory
                .select(bom.parentItemId, bom.childItemId, bom.qtyPerUnit, bom.scrapRate, bom.seq)
                .from(bom)
                .where(bom.active.isTrue().and(bom.parentItemId.in(parentItemIds)))
                .orderBy(bom.parentItemId.asc(), bom.seq.asc(), bom.childItemId.asc())
                .fetch();

        for (Tuple row : rows) {
            byParent.get(row.get(bom.parentItemId)).add(new BomSnapshotEvent.Component(
                    row.get(bom.childItemId),
                    row.get(bom.qtyPerUnit),
                    row.get(bom.scrapRate),
                    row.get(bom.seq)));
        }
        return byParent;
    }

    /** 캘린더가 등록된 (공장, 월) 전체. */
    public List<PlantMonth> calendarMonths() {
        return jdbc.query("""
                        SELECT DISTINCT plant_id, to_char(calendar_date, 'YYYY-MM') AS ym
                        FROM master_db.production_calendar
                        ORDER BY plant_id, ym
                        """,
                (rs, n) -> new PlantMonth(rs.getLong(1), YearMonth.parse(rs.getString(2))));
    }

    /**
     * 한 달의 등록일. 미등록일은 빠진다.
     *
     * <p>JDBC가 아니라 JPQL이다 — 같은 트랜잭션에서 방금 저장한 캘린더를 읽어야 하는데,
     * JPA 쪽 쓰기는 JPQL 조회가 일으키는 flush로만 DB에 내려간다.
     */
    public List<CalendarSnapshotEvent.Day> calendarDays(long plantId, YearMonth month) {
        LocalDate from = month.atDay(1);
        LocalDate to = month.atEndOfMonth();
        return queryFactory.select(calendar.id.calendarDate, calendar.workingDay)
                .from(calendar)
                .where(calendar.id.plantId.eq(plantId)
                        .and(calendar.id.calendarDate.between(from, to)))
                .orderBy(calendar.id.calendarDate.asc())
                .fetch().stream()
                .map(row -> new CalendarSnapshotEvent.Day(
                        row.get(calendar.id.calendarDate), row.get(calendar.workingDay)))
                .toList();
    }

    /**
     * 대조용 요약. <b>식이 scm의 {@code ReadModelStore.digest()}와 글자 그대로 같아야 한다</b> —
     * 테이블과 필터만 다르다.
     *
     * <ul>
     *   <li>item — 삭제 포함 전 품목. 버전과 MRP가 읽는 필드</li>
     *   <li>bom — 활성 행</li>
     *   <li>calendar — 등록일 전체</li>
     *   <li>line — 비활성 포함 전 라인</li>
     * </ul>
     */
    public List<SnapshotDigest> digest() {
        return List.of(
                digestOf("item", """
                        SELECT count(*), md5(coalesce(string_agg(concat_ws('|', item_id, version,
                               is_deleted, item_code, item_type, lead_time_days, lot_sizing_policy,
                               lot_size, poq_periods, moq, rounding_value, safety_stock, setup_group),
                               ',' ORDER BY item_id), ''))
                        FROM master_db.item
                        """),
                digestOf("bom", """
                        SELECT count(*), md5(coalesce(string_agg(concat_ws('|', parent_item_id,
                               child_item_id, qty_per_unit, scrap_rate, seq),
                               ',' ORDER BY parent_item_id, child_item_id), ''))
                        FROM master_db.bom WHERE is_active
                        """),
                digestOf("calendar", """
                        SELECT count(*), md5(coalesce(string_agg(concat_ws('|', plant_id,
                               calendar_date, is_working_day),
                               ',' ORDER BY plant_id, calendar_date), ''))
                        FROM master_db.production_calendar
                        """),
                digestOf("line", """
                        SELECT count(*), md5(coalesce(string_agg(concat_ws('|', line_id, plant_id,
                               line_code, name, daily_capacity, setup_group, is_active),
                               ',' ORDER BY line_id), ''))
                        FROM master_db.line
                        """));
    }

    private SnapshotDigest digestOf(String kind, String sql) {
        return jdbc.queryForObject(sql, (rs, n) -> new SnapshotDigest(kind, rs.getLong(1), rs.getString(2)));
    }

    public record PlantMonth(long plantId, YearMonth month) {
    }
}
