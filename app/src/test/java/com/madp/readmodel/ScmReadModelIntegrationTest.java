package com.madp.readmodel;

import com.madp.common.api.BomQueryPort;
import com.madp.common.api.CalendarQueryPort;
import com.madp.common.api.ItemQueryPort;
import com.madp.common.api.MasterSnapshotPort;
import com.madp.common.api.ProductionPlanQueryPort;
import com.madp.common.api.calendar.WorkingCalendar;
import com.madp.common.api.dto.BomComponent;
import com.madp.common.api.dto.ItemInfo;
import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.common.api.dto.ProductionPlanInfo;
import com.madp.domain.master.api.dto.BomComponentRequest;
import com.madp.domain.master.api.dto.BomRegisterRequest;
import com.madp.domain.master.api.dto.CalendarDtos.CalendarBulkRequest;
import com.madp.domain.master.api.dto.CalendarDtos.CalendarDayRequest;
import com.madp.domain.master.api.dto.ItemCreateRequest;
import com.madp.domain.master.api.dto.ItemUpdateRequest;
import com.madp.domain.master.application.BomService;
import com.madp.domain.master.application.CalendarService;
import com.madp.domain.master.application.ItemService;
import com.madp.domain.master.domain.entity.ItemType;
import com.madp.domain.production.api.dto.ProductionPlanDtos.ProductionPlanCreateRequest;
import com.madp.domain.production.application.ProductionPlanService;
import com.madp.domain.scm.api.ReadModelController;
import com.madp.domain.scm.infrastructure.readmodel.ReadModelBomQueryAdapter;
import com.madp.domain.scm.infrastructure.readmodel.ReadModelCalendarQueryAdapter;
import com.madp.domain.scm.infrastructure.readmodel.ReadModelItemQueryAdapter;
import com.madp.domain.scm.infrastructure.readmodel.ReadModelProductionPlanQueryAdapter;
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
 * scm Read-Model — master·production 서비스를 실제로 거쳐 채우고, 원천 포트와 같은 답을 내는지 본다.
 *
 * <p>여기서 확인하는 것은 셋이다.
 * <ol>
 *   <li><b>이벤트로만 채워진다.</b> 테스트는 {@code rm_*}에 직접 쓰지 않는다. master
 *       서비스를 부르면 커밋 뒤 소비자가 반영한다</li>
 *   <li><b>master 포트와 같은 답.</b> MRP가 포트를 바꿔 읽어도 입력이 같아야 한다</li>
 *   <li><b>이벤트 밖에서 생긴 데이터는 재발행으로 채운다.</b> SQL로 넣은 시드처럼</li>
 * </ol>
 */
@DisplayName("scm Read-Model — 품목·BOM·캘린더·생산계획 스냅샷")
class ScmReadModelIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private ItemService itemService;

    @Autowired
    private BomService bomService;

    @Autowired
    private ItemQueryPort masterItems;

    @Autowired
    private BomQueryPort masterBoms;

    @Autowired
    private MasterSnapshotPort replayPort;

    @Autowired
    private CalendarService calendarService;

    @Autowired
    private ProductionPlanService productionPlanService;

    @Autowired
    private CalendarQueryPort sourceCalendar;

    @Autowired
    private ProductionPlanQueryPort sourcePlans;

    @Autowired
    private ReadModelController readModelController;

    @Autowired
    private JdbcTemplate jdbc;

    /** 다른 테스트와 겹치지 않는 공장. */
    private static final long PLANT = 9L;
    private static final YearMonth SEPTEMBER = YearMonth.of(2026, 9);

    private ReadModelItemQueryAdapter readModelItems;
    private ReadModelBomQueryAdapter readModelBoms;

    @BeforeEach
    void setUp() {
        readModelItems = new ReadModelItemQueryAdapter(jdbc);
        readModelBoms = new ReadModelBomQueryAdapter(jdbc);
        clean();
    }

    @AfterEach
    void clean() {
        jdbc.execute("DELETE FROM master_db.bom WHERE parent_item_id IN "
                + "(SELECT item_id FROM master_db.item WHERE item_code LIKE 'IT-RM-%')");
        jdbc.execute("DELETE FROM master_db.item WHERE item_code LIKE 'IT-RM-%'");
        jdbc.update("DELETE FROM production_db.production_plan WHERE plant_id = ?", PLANT);
        jdbc.update("DELETE FROM master_db.production_calendar WHERE plant_id = ?", PLANT);
        jdbc.update("DELETE FROM master_db.plant WHERE plant_id = ?", PLANT);
        jdbc.execute("TRUNCATE master_db.outbox_event, production_db.outbox_event, "
                + "scm_db.processed_event, scm_db.rm_item, scm_db.rm_bom, scm_db.rm_bom_snapshot, "
                + "scm_db.rm_calendar_day, scm_db.rm_calendar_snapshot, scm_db.rm_production_plan");
    }

    /** 공장은 시드 대상이라 SQL로 넣는다. 캘린더 등록이 공장 존재를 확인한다. */
    private void createPlantWithSeptemberCalendar() {
        jdbc.update("""
                INSERT INTO master_db.plant (plant_id, plant_code, name, timezone, is_active,
                                             created_at, created_by, updated_at, updated_by)
                VALUES (?, 'IT-PLANT-9', 'IT', 'Asia/Seoul', true, now(), 'IT', now(), 'IT')
                """, PLANT);
        List<CalendarDayRequest> days = new ArrayList<>();
        for (int d = 1; d <= SEPTEMBER.lengthOfMonth(); d++) {
            LocalDate date = SEPTEMBER.atDay(d);
            boolean working = date.getDayOfWeek().getValue() < 6;
            days.add(new CalendarDayRequest(date, working, "1", working ? "WORKING" : "WEEKEND"));
        }
        calendarService.registerBulk(new CalendarBulkRequest(PLANT, days), false);
    }

    private long createPlan(long itemId) {
        return productionPlanService.create(new ProductionPlanCreateRequest(
                        PLANT, null, itemId, null, null, LocalDate.of(2026, 9, 15),
                        new BigDecimal("40")))
                .plan().productionPlanId();
    }

    private long createItem(String code, ItemType type, Integer leadTime) {
        return itemService.create(new ItemCreateRequest(code, code, type, "EA", 1L, leadTime,
                LotSizingPolicy.L4L, null, null, null, null, BigDecimal.ZERO, null, null)).itemId();
    }

    private void registerBom(long parent, long... children) {
        List<BomComponentRequest> components = new ArrayList<>();
        for (int i = 0; i < children.length; i++) {
            components.add(new BomComponentRequest(children[i], new BigDecimal("2"),
                    new BigDecimal("0.01"), "EA", i + 1));
        }
        bomService.register(new BomRegisterRequest(parent, components));
    }

    private static List<ItemInfo> sorted(List<ItemInfo> items) {
        return items.stream().sorted(Comparator.comparingLong(ItemInfo::itemId)).toList();
    }

    private static List<BomComponent> sortedComponents(List<BomComponent> components) {
        return components.stream()
                .sorted(Comparator.comparingLong(BomComponent::parentItemId)
                        .thenComparingLong(BomComponent::childItemId))
                .toList();
    }

    @Test
    @DisplayName("★ 품목·BOM 등록이 이벤트로 흘러가 master 포트와 같은 답을 낸다")
    void registrationFlowsIntoReadModel() {
        long fg = createItem("IT-RM-FG", ItemType.FERT, 3);
        long sa = createItem("IT-RM-SA", ItemType.HALB, 2);
        long rm = createItem("IT-RM-RM", ItemType.ROH, 5);
        registerBom(fg, sa, rm);
        registerBom(sa, rm);

        List<Long> ids = List.of(fg, sa, rm);
        assertThat(sorted(readModelItems.findAllByIds(ids)))
                .isEqualTo(sorted(masterItems.findAllByIds(ids)));
        assertThat(sortedComponents(readModelBoms.findAllComponents()))
                .isEqualTo(sortedComponents(masterBoms.findAllComponents()));
        assertThat(readModelBoms.findAllItemIdsInBom())
                .containsExactlyInAnyOrderElementsOf(masterBoms.findAllItemIdsInBom());
        assertThat(readModelBoms.findAllActiveEdges())
                .containsExactlyInAnyOrderElementsOf(masterBoms.findAllActiveEdges());
    }

    @Test
    @DisplayName("★ 수정이 반영된다 — 스냅샷이 flush 뒤의 버전을 실어 낡은 것으로 버려지지 않는다")
    void updateReachesReadModel() {
        long rm = createItem("IT-RM-RM", ItemType.ROH, 5);
        Long createdVersion = jdbc.queryForObject(
                "SELECT version FROM scm_db.rm_item WHERE item_id = ?", Long.class, rm);

        itemService.update(rm, new ItemUpdateRequest("IT-RM-RM", ItemType.ROH, "EA", 1L, 9,
                LotSizingPolicy.FOQ, new BigDecimal("500"), null, null, null,
                new BigDecimal("200"), null, null));

        ItemInfo projected = readModelItems.findById(rm).orElseThrow();
        assertThat(projected.leadTimeDays()).isEqualTo(9);
        assertThat(projected.lotSizingPolicy()).isEqualTo(LotSizingPolicy.FOQ);
        assertThat(projected).isEqualTo(masterItems.findById(rm).orElseThrow());
        assertThat(jdbc.queryForObject(
                "SELECT version FROM scm_db.rm_item WHERE item_id = ?", Long.class, rm))
                .isGreaterThan(createdVersion);
    }

    @Test
    @DisplayName("삭제도 스냅샷이다 — 행은 남고 조회에서 빠진다")
    void deleteHidesItem() {
        long rm = createItem("IT-RM-RM", ItemType.ROH, 5);

        itemService.delete(rm);

        assertThat(readModelItems.findById(rm)).isEmpty();
        assertThat(readModelItems.exists(rm)).isFalse();
        assertThat(jdbc.queryForObject(
                "SELECT is_deleted FROM scm_db.rm_item WHERE item_id = ?", Boolean.class, rm))
                .isTrue();
    }

    @Test
    @DisplayName("★ 구성품 추가 등록은 상위 전체로 교체된다 — 요청분만 실으면 기존 구성품이 지워진다")
    void addingComponentsKeepsExistingOnes() {
        long fg = createItem("IT-RM-FG", ItemType.FERT, 3);
        long a = createItem("IT-RM-A", ItemType.ROH, 5);
        long b = createItem("IT-RM-B", ItemType.ROH, 5);

        registerBom(fg, a);
        registerBom(fg, b);

        assertThat(jdbc.queryForList(
                "SELECT child_item_id FROM scm_db.rm_bom WHERE parent_item_id = ?", Long.class, fg))
                .containsExactlyInAnyOrder(a, b);
    }

    @Test
    @DisplayName("★ 이벤트 없이 들어간 데이터는 재발행으로 채운다 — 다시 돌려도 같다")
    void replayFillsWhatBypassedEvents() {
        long fg = createItem("IT-RM-FG", ItemType.FERT, 3);
        long rm = createItem("IT-RM-RM", ItemType.ROH, 5);
        registerBom(fg, rm);
        // 시드처럼 SQL로 들어가 이벤트가 없었던 상태를 만든다
        jdbc.execute("TRUNCATE scm_db.processed_event, scm_db.rm_item, scm_db.rm_bom, "
                + "scm_db.rm_bom_snapshot");
        assertThat(readModelItems.findAllByIds(List.of(fg, rm))).isEmpty();

        MasterSnapshotPort.ReplayResult first = replayPort.replayAll();
        List<ItemInfo> afterFirst = sorted(readModelItems.findAllByIds(List.of(fg, rm)));
        MasterSnapshotPort.ReplayResult second = replayPort.replayAll();

        assertThat(first.items()).isGreaterThanOrEqualTo(2);
        assertThat(first.bomParents()).isGreaterThanOrEqualTo(1);
        assertThat(afterFirst).isEqualTo(sorted(masterItems.findAllByIds(List.of(fg, rm))));
        assertThat(sorted(readModelItems.findAllByIds(List.of(fg, rm)))).isEqualTo(afterFirst);
        assertThat(second.items()).isEqualTo(first.items());
        assertThat(jdbc.queryForList(
                "SELECT child_item_id FROM scm_db.rm_bom WHERE parent_item_id = ?", Long.class, fg))
                .containsExactly(rm);
    }

    @Test
    @DisplayName("★ 캘린더 등록이 달 단위 스냅샷으로 흘러가 원천과 같은 계산기를 만든다")
    void calendarFlowsIntoReadModel() {
        createPlantWithSeptemberCalendar();

        LocalDate from = LocalDate.of(2026, 8, 25);
        LocalDate to = LocalDate.of(2026, 10, 5);
        WorkingCalendar projected = new ReadModelCalendarQueryAdapter(jdbc).load(PLANT, from, to);
        WorkingCalendar source = sourceCalendar.load(PLANT, from, to);

        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            assertThat(projected.hasData(date)).as("registered %s", date)
                    .isEqualTo(source.hasData(date));
            if (source.hasData(date)) {
                assertThat(projected.isWorkingDay(date)).as("working %s", date)
                        .isEqualTo(source.isWorkingDay(date));
            }
        }
        assertThat(projected.hasData(LocalDate.of(2026, 8, 31)))
                .as("미등록일은 미등록으로 남는다 — 평일로 채우지 않는다").isFalse();
    }

    @Test
    @DisplayName("★ 확정한 생산계획만 보인다 — DRAFT는 scm에게 없는 계획이다")
    void onlyConfirmedPlansAreProjected() {
        createPlantWithSeptemberCalendar();
        long fg = createItem("IT-RM-FG", ItemType.FERT, 3);
        long planId = createPlan(fg);

        ReadModelProductionPlanQueryAdapter readModel = new ReadModelProductionPlanQueryAdapter(jdbc);
        assertThat(readModel.findById(planId)).as("DRAFT").isEmpty();

        productionPlanService.confirm(planId);

        LocalDate from = LocalDate.of(2026, 9, 1);
        LocalDate to = LocalDate.of(2026, 9, 30);
        List<ProductionPlanInfo> projected = readModel.findConfirmedBetween(PLANT, from, to);
        assertThat(projected).isEqualTo(sourcePlans.findConfirmedBetween(PLANT, from, to));
        assertThat(projected).extracting(ProductionPlanInfo::productionPlanId)
                .containsExactly(planId);
        assertThat(jdbc.queryForObject(
                "SELECT version FROM scm_db.rm_production_plan WHERE production_plan_id = ?",
                Long.class, planId))
                .as("확정 후 flush된 버전을 싣는다")
                .isEqualTo(jdbc.queryForObject(
                        "SELECT version FROM production_db.production_plan WHERE production_plan_id = ?",
                        Long.class, planId));
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("★ 대조가 어긋남을 잡고, 재동기화 뒤에는 전부 일치한다")
    void reconcileDetectsDriftAndResyncRepairs() {
        createPlantWithSeptemberCalendar();
        long fg = createItem("IT-RM-FG", ItemType.FERT, 3);
        long rm = createItem("IT-RM-RM", ItemType.ROH, 5);
        registerBom(fg, rm);
        productionPlanService.confirm(createPlan(fg));

        readModelController.resync(false);
        assertThat(readModelController.reconcile().data()).containsEntry("inSync", true);

        // 이벤트 하나가 유실된 상태를 만든다
        jdbc.update("DELETE FROM scm_db.rm_item WHERE item_id = ?", rm);
        Map<String, Object> drifted = readModelController.reconcile().data();
        assertThat(drifted).containsEntry("inSync", false);
        assertThat((List<Map<String, Object>>) drifted.get("kinds"))
                .filteredOn(kind -> Boolean.FALSE.equals(kind.get("inSync")))
                .extracting(kind -> kind.get("kind"))
                .containsExactly("item");

        readModelController.resync(false);
        assertThat(readModelController.reconcile().data()).containsEntry("inSync", true);
    }
}
