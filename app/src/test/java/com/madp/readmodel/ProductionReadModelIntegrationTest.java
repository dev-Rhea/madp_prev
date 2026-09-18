package com.madp.readmodel;

import com.madp.common.api.CalendarQueryPort;
import com.madp.common.api.ItemQueryPort;
import com.madp.common.api.LineQueryPort;
import com.madp.common.api.calendar.WorkingCalendar;
import com.madp.common.api.dto.ItemInfo;
import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.domain.master.api.dto.CalendarDtos.CalendarBulkRequest;
import com.madp.domain.master.api.dto.CalendarDtos.CalendarDayRequest;
import com.madp.domain.master.api.dto.ItemCreateRequest;
import com.madp.domain.master.api.dto.MasterDtos.LineRequest;
import com.madp.domain.master.application.CalendarService;
import com.madp.domain.master.application.ItemService;
import com.madp.domain.master.application.MasterDataService;
import com.madp.domain.master.domain.entity.ItemType;
import com.madp.domain.production.api.ProductionReadModelController;
import com.madp.domain.production.infrastructure.readmodel.ReadModelCalendarQueryAdapter;
import com.madp.domain.production.infrastructure.readmodel.ReadModelItemQueryAdapter;
import com.madp.domain.production.infrastructure.readmodel.ReadModelLineQueryAdapter;
import com.madp.domain.scm.api.ReadModelController;
import com.madp.support.IntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * production Read-Model — master 서비스를 거쳐 채우고, master 포트와 같은 답을 내는지 본다.
 *
 * <p>scm의 {@code ScmReadModelIntegrationTest}와 짝이다. 같은 master 이벤트를 두 서비스가
 * 각자 반영하는지, 그리고 라인처럼 production만 담는 종류가 scm 대조를 깨지 않는지도 본다.
 */
@DisplayName("production Read-Model — 품목·라인·캘린더 스냅샷")
class ProductionReadModelIntegrationTest extends IntegrationTestSupport {

    private static final long PLANT = 8L;
    private static final YearMonth SEPTEMBER = YearMonth.of(2026, 9);

    @Autowired
    private ItemService itemService;

    @Autowired
    private MasterDataService masterDataService;

    @Autowired
    private CalendarService calendarService;

    @Autowired
    private ItemQueryPort masterItems;

    @Autowired
    private LineQueryPort masterLines;

    @Autowired
    private CalendarQueryPort masterCalendar;

    @Autowired
    private ProductionReadModelController productionReadModel;

    @Autowired
    private ReadModelController scmReadModel;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void clean() {
        jdbc.execute("DELETE FROM master_db.item WHERE item_code LIKE 'IT-PRM-%'");
        jdbc.update("DELETE FROM master_db.line WHERE plant_id = ?", PLANT);
        jdbc.update("DELETE FROM master_db.production_calendar WHERE plant_id = ?", PLANT);
        jdbc.update("DELETE FROM master_db.plant WHERE plant_id = ?", PLANT);
        jdbc.execute("TRUNCATE master_db.outbox_event, production_db.processed_event, "
                + "production_db.rm_item, production_db.rm_line, production_db.rm_calendar_day, "
                + "production_db.rm_calendar_snapshot, scm_db.processed_event, scm_db.rm_item, "
                + "scm_db.rm_bom, scm_db.rm_bom_snapshot, scm_db.rm_calendar_day, "
                + "scm_db.rm_calendar_snapshot, scm_db.rm_production_plan");
    }

    private void createPlant() {
        jdbc.update("""
                INSERT INTO master_db.plant (plant_id, plant_code, name, timezone, is_active,
                                             created_at, created_by, updated_at, updated_by)
                VALUES (?, 'IT-PLANT-8', 'IT', 'Asia/Seoul', true, now(), 'IT', now(), 'IT')
                """, PLANT);
    }

    private long createItem(String code) {
        return itemService.create(new ItemCreateRequest(code, code, ItemType.FERT, "EA", PLANT, 3,
                LotSizingPolicy.L4L, null, null, null, null, BigDecimal.ZERO, "PAINT-RED", null))
                .itemId();
    }

    private void registerSeptember() {
        List<CalendarDayRequest> days = new ArrayList<>();
        for (int d = 1; d <= SEPTEMBER.lengthOfMonth(); d++) {
            LocalDate date = SEPTEMBER.atDay(d);
            boolean working = date.getDayOfWeek().getValue() < 6;
            days.add(new CalendarDayRequest(date, working, "1", working ? "WORKING" : "WEEKEND"));
        }
        calendarService.registerBulk(new CalendarBulkRequest(PLANT, days), false);
    }

    @Test
    @DisplayName("★ 품목·라인·캘린더가 이벤트로 흘러가 master 포트와 같은 답을 낸다")
    void flowsIntoReadModel() {
        createPlant();
        long a = createItem("IT-PRM-A");
        long b = createItem("IT-PRM-B");
        long line = masterDataService.createLine(new LineRequest(
                PLANT, "IT-PRM-LINE", "IT line", new BigDecimal("500"), "PAINT")).lineId();
        registerSeptember();

        List<ItemInfo> projected = new ReadModelItemQueryAdapter(jdbc).findAllByIds(List.of(a, b));
        assertThat(projected.stream().sorted(Comparator.comparingLong(ItemInfo::itemId)).toList())
                .isEqualTo(masterItems.findAllByIds(List.of(a, b)).stream()
                        .sorted(Comparator.comparingLong(ItemInfo::itemId)).toList());

        ReadModelLineQueryAdapter lines = new ReadModelLineQueryAdapter(jdbc);
        assertThat(lines.findById(line)).isEqualTo(masterLines.findById(line));
        assertThat(lines.findActiveByPlant(PLANT)).isEqualTo(masterLines.findActiveByPlant(PLANT));

        LocalDate from = LocalDate.of(2026, 8, 28);
        LocalDate to = LocalDate.of(2026, 10, 2);
        WorkingCalendar rm = new ReadModelCalendarQueryAdapter(jdbc).load(PLANT, from, to);
        WorkingCalendar source = masterCalendar.load(PLANT, from, to);
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            assertThat(rm.hasData(date)).as("registered %s", date).isEqualTo(source.hasData(date));
            if (source.hasData(date)) {
                assertThat(rm.isWorkingDay(date)).as("working %s", date)
                        .isEqualTo(source.isWorkingDay(date));
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("★ 대조가 라인 누락과 고아 행을 잡고, 재동기화·재구축 뒤 일치한다 — scm 대조는 라인을 보지 않는다")
    void reconcileCoversLinesAndScmIgnoresThem() {
        createPlant();
        createItem("IT-PRM-A");
        long line = masterDataService.createLine(new LineRequest(
                PLANT, "IT-PRM-LINE", "IT line", new BigDecimal("500"), "PAINT")).lineId();
        registerSeptember();

        productionReadModel.resync(false);
        assertThat(productionReadModel.reconcile().data()).containsEntry("inSync", true);

        jdbc.update("DELETE FROM production_db.rm_line WHERE line_id = ?", line);
        Map<String, Object> drifted = productionReadModel.reconcile().data();
        assertThat(drifted).containsEntry("inSync", false);
        assertThat((List<Map<String, Object>>) drifted.get("kinds"))
                .filteredOn(kind -> Boolean.FALSE.equals(kind.get("inSync")))
                .extracting(kind -> kind.get("kind"))
                .containsExactly("line");

        productionReadModel.resync(false);
        assertThat(productionReadModel.reconcile().data()).containsEntry("inSync", true);

        // 원천에서 이벤트 없이 사라진 행(고아)은 재발행으로 지워지지 않는다 — 재구축이 필요하다
        jdbc.update("""
                INSERT INTO production_db.rm_item (item_id, version, item_code, item_type,
                                                   is_deleted, synced_at)
                VALUES (987654321, 0, 'IT-PRM-ORPHAN', 'ROH', false, now())
                """);
        assertThat(productionReadModel.reconcile().data()).containsEntry("inSync", false);
        productionReadModel.resync(false);
        assertThat(productionReadModel.reconcile().data())
                .as("재발행만으로는 고아가 남는다").containsEntry("inSync", false);
        productionReadModel.resync(true);
        assertThat(productionReadModel.reconcile().data()).containsEntry("inSync", true);

        // 같은 재발행을 scm도 받았다. scm은 라인을 담지 않으므로 대조에서 빠져야 한다
        Map<String, Object> scm = scmReadModel.reconcile().data();
        assertThat((List<Map<String, Object>>) scm.get("kinds"))
                .extracting(kind -> kind.get("kind"))
                .doesNotContain("line");
    }
}
