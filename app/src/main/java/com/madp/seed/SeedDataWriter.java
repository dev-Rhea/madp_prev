package com.madp.seed;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 생성된 데이터셋을 테이블에 적재한다.
 *
 * <p>컬럼 순서와 CSV 필드 순서가 어긋나면 값이 옆 컬럼으로 들어간다. 타입이 맞으면
 * 에러도 안 나므로 <b>여기가 조용히 틀리기 가장 쉬운 자리</b>다. 컬럼 목록과 매핑 함수를
 * 나란히 두어 눈으로 대조되게 했다.
 */
public final class SeedDataWriter {

    private static final Logger log = LoggerFactory.getLogger(SeedDataWriter.class);

    private static final String ITEM_COLUMNS =
            "item_id, item_code, name, item_type, unit, plant_id, lead_time_days, "
                    + "lot_sizing_policy, lot_size, moq, rounding_value, safety_stock, "
                    + "setup_group, is_deleted, version, created_at, updated_at, created_by";

    private static final String BOM_COLUMNS =
            "parent_item_id, child_item_id, qty_per_unit, unit, scrap_rate, seq, "
                    + "effective_from, effective_to, is_active, created_at, updated_at, created_by";

    private static final String INVENTORY_COLUMNS =
            "item_id, warehouse_id, on_hand_qty, allocated_qty, on_order_qty, as_of_date, "
                    + "created_at, updated_at, created_by";

    private static final String RECEIPT_COLUMNS =
            "item_id, expected_date, qty, source_type, source_ref, "
                    + "created_at, updated_at, created_by";

    private static final String DEMAND_PLAN_COLUMNS =
            "sales_channel_id, item_id, year_month, target_qty, consumed_qty, status, "
                    + "version, created_at, updated_at, created_by";

    /** 배치·시드가 남기는 변경. 감사 컬럼 규약과 맞춘다. */
    private static final String SYSTEM = "SYSTEM";

    private static final String FOREVER = "9999-12-31";

    private final CopyBulkWriter copyWriter;
    private final DataSource dataSource;

    public SeedDataWriter(CopyBulkWriter copyWriter, DataSource dataSource) {
        this.copyWriter = copyWriter;
        this.dataSource = dataSource;
    }

    public void write(SeedRows.DataSet data) {
        String now = java.time.Instant.now().toString();

        copyWriter.copyIn("master_db.item", ITEM_COLUMNS, data.items(), item ->
                CopyBulkWriter.csvLine(
                        item.itemId(), item.itemCode(), item.name(), item.itemType(),
                        item.unit(), item.plantId(), item.leadTimeDays(),
                        item.lotSizingPolicy(), item.lotSize(), item.moq(),
                        item.roundingValue(), item.safetyStock(), item.setupGroup(),
                        false, 0, now, now, SYSTEM));

        copyWriter.copyIn("master_db.bom", BOM_COLUMNS, data.boms(), bom ->
                CopyBulkWriter.csvLine(
                        bom.parentItemId(), bom.childItemId(), bom.qtyPerUnit(), bom.unit(),
                        bom.scrapRate(), bom.seq(), bom.effectiveFrom(), FOREVER, true,
                        now, now, SYSTEM));

        copyWriter.copyIn("scm_db.inventory", INVENTORY_COLUMNS, data.inventories(), inv ->
                CopyBulkWriter.csvLine(
                        inv.itemId(), inv.warehouseId(), inv.onHandQty(), 0, 0, inv.asOfDate(),
                        now, now, SYSTEM));

        copyWriter.copyIn("scm_db.scheduled_receipt", RECEIPT_COLUMNS,
                data.scheduledReceipts(), receipt ->
                        CopyBulkWriter.csvLine(
                                receipt.itemId(), receipt.expectedDate(), receipt.qty(),
                                receipt.sourceType(), receipt.sourceRef(), now, now, SYSTEM));

        copyWriter.copyIn("demand_db.demand_plan", DEMAND_PLAN_COLUMNS,
                data.demandPlans(), plan ->
                        CopyBulkWriter.csvLine(
                                plan.salesChannelId(), plan.itemId(), plan.yearMonth(),
                                plan.targetQty(), 0, plan.status(), 0, now, now, SYSTEM));
    }

    /**
     * 기존 데이터 제거.
     *
     * <p>{@code TRUNCATE}는 {@code DELETE}보다 빠르고 시퀀스도 되돌린다.
     * 스키마 간 FK가 없으므로 {@code CASCADE} 없이 순서만 맞추면 된다.
     */
    public void truncate(String... tables) {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {

            for (String table : tables) {
                statement.executeUpdate("TRUNCATE TABLE " + table + " RESTART IDENTITY");
                log.info("truncated {}", table);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("failed to truncate seed tables", e);
        }
    }
}
