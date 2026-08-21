package com.madp.seed;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * 더미 데이터 생성기. <b>순수 계산이다</b> — DB도 Spring도 모른다.
 *
 * <p><b>순환을 구조적으로 불가능하게 만든다.</b> 레벨을 먼저 할당하고 <b>상위 레벨이
 * 하위 레벨만 참조</b>하게 하면 순환이 수학적으로 성립할 수 없다. 생성 후 순환 검사를
 * 돌리는 것보다 애초에 만들 수 없게 하는 편이 확실하다.
 *
 * <p><b>검증하고 싶은 상황을 의도적으로 심는다.</b> 랜덤만 돌리면 리드타임이 전부
 * 적당해서 ERR_SC_901이 한 번도 안 나오거나, 재고가 넉넉해 순소요량이 전부 0이 되어
 * MRP 결과가 비어버린다. 그러면 무엇도 검증되지 않는다.
 *
 * <p><b>결정적이다.</b> 같은 {@code randomSeed}면 같은 데이터가 나온다. 성능 Before/After를
 * 비교하려면 데이터가 고정되어야 한다.
 */
public final class DummyDataGenerator {

    /** 재고 0인 품목 비율 — 위험도 HIGH가 나오게 한다. */
    private static final double ZERO_STOCK_RATIO = 0.20;

    /** 리드타임 30일 이상 비율 — 발주일이 과거로 나오는 케이스(ERR_SC_901). */
    private static final double LONG_LEAD_TIME_RATIO = 0.10;

    /** 리드타임 미설정 비율 — ERR_SC_904 경로 검증. */
    private static final double NULL_LEAD_TIME_RATIO = 0.02;

    /** MOQ·배수 설정 비율 — Lot Sizing 검증. */
    private static final double LOT_SIZING_RATIO = 0.30;

    /** 스크랩률이 0이 아닌 비율. */
    private static final double SCRAP_RATE_RATIO = 0.40;

    /** 얕은 경로와 깊은 경로에 동시 등장시킬 자재 수. LLC 검증의 핵심 케이스. */
    private static final int MULTI_DEPTH_SEED_COUNT = 20;

    private static final String[] SETUP_GROUPS =
            {"PAINT-RED", "PAINT-BLUE", "PAINT-WHITE", "ASSY-A", "ASSY-B"};

    private final SeedSpec spec;
    private final Random random;
    private final LocalDate today;

    public DummyDataGenerator(SeedSpec spec, LocalDate today) {
        this.spec = spec;
        this.random = new Random(spec.randomSeed());
        this.today = today;
    }

    public SeedRows.DataSet generate() {
        long[][] idsByLevel = allocateIds();

        List<SeedRows.Item> items = generateItems(idsByLevel);

        List<SeedRows.Bom> boms = new ArrayList<>();
        List<Long> multiDepth = generateBoms(idsByLevel, boms);

        List<SeedRows.Inventory> inventories = generateInventories(items);
        List<SeedRows.ScheduledReceipt> receipts = generateReceipts(items);
        List<SeedRows.DemandPlan> demandPlans = generateDemandPlans(idsByLevel[0]);

        return new SeedRows.DataSet(items, boms, inventories, receipts, demandPlans,
                summarize(items, boms, inventories, multiDepth));
    }

    /**
     * 실제 생성 결과에서 집계한다.
     *
     * <p>생성 중에 카운터를 올리지 않는 이유 — 비율은 확률로 뽑히므로 "의도한 비율"과
     * "실제 나온 개수"가 다르다. 검증에서 대조해야 할 값은 후자다.
     */
    private static SeedRows.SeededCases summarize(List<SeedRows.Item> items,
                                                  List<SeedRows.Bom> boms,
                                                  List<SeedRows.Inventory> inventories,
                                                  List<Long> multiDepth) {
        int zeroStock = 0;
        for (SeedRows.Inventory inventory : inventories) {
            if (inventory.onHandQty().signum() == 0) {
                zeroStock++;
            }
        }
        int longLeadTime = 0;
        int nullLeadTime = 0;
        int lotSizing = 0;
        for (SeedRows.Item item : items) {
            if (item.leadTimeDays() == null) {
                nullLeadTime++;
            } else if (item.leadTimeDays() >= 30) {
                longLeadTime++;
            }
            if (item.moq() != null || item.roundingValue() != null) {
                lotSizing++;
            }
        }
        int scrapRate = 0;
        for (SeedRows.Bom bom : boms) {
            if (bom.scrapRate().signum() > 0) {
                scrapRate++;
            }
        }
        return new SeedRows.SeededCases(
                multiDepth, zeroStock, longLeadTime, nullLeadTime, lotSizing, scrapRate);
    }

    /** 레벨별로 ID 구간을 미리 잘라둔다. 이 배치가 순환 불가능성의 근거다. */
    private long[][] allocateIds() {
        long[][] idsByLevel = new long[spec.levelCount()][];
        long next = 1;
        for (int level = 0; level < spec.levelCount(); level++) {
            int count = spec.itemsAt(level);
            long[] ids = new long[count];
            for (int i = 0; i < count; i++) {
                ids[i] = next++;
            }
            idsByLevel[level] = ids;
        }
        return idsByLevel;
    }

    private List<SeedRows.Item> generateItems(long[][] idsByLevel) {
        List<SeedRows.Item> items = new ArrayList<>(spec.totalItems());

        for (int level = 0; level < spec.levelCount(); level++) {
            String itemType = itemTypeOf(level);
            for (long itemId : idsByLevel[level]) {
                items.add(new SeedRows.Item(
                        itemId,
                        "%s-%06d".formatted(itemType, itemId),
                        "%s item %d (L%d)".formatted(itemType, itemId, level),
                        itemType,
                        random.nextInt(10) == 0 ? "KG" : "EA",
                        spec.plantId(),
                        leadTimeDays(),
                        lotSizingPolicy(),
                        null,
                        null,
                        null,
                        safetyStock(),
                        SETUP_GROUPS[random.nextInt(SETUP_GROUPS.length)]));
            }
        }
        return withLotSizingParameters(items);
    }

    /**
     * Lot Sizing 파라미터를 채운다.
     *
     * <p>정책과 값을 따로 뽑으면 "FOQ인데 lotSize가 없는" 조합이 생겨 등록 자체가
     * ERR_SC_005로 거부된다. 정책이 정해진 뒤에 그에 맞는 값을 넣어야 한다.
     */
    private List<SeedRows.Item> withLotSizingParameters(List<SeedRows.Item> items) {
        List<SeedRows.Item> result = new ArrayList<>(items.size());
        for (SeedRows.Item item : items) {
            BigDecimal lotSize = "FOQ".equals(item.lotSizingPolicy())
                    ? BigDecimal.valueOf(100L * (1 + random.nextInt(10)))
                    : null;
            boolean withLotSizing = random.nextDouble() < LOT_SIZING_RATIO;
            BigDecimal moq = withLotSizing
                    ? BigDecimal.valueOf(50L * (1 + random.nextInt(4))) : null;
            BigDecimal rounding = withLotSizing
                    ? BigDecimal.valueOf(25L * (1 + random.nextInt(4))) : null;

            result.add(new SeedRows.Item(
                    item.itemId(), item.itemCode(), item.name(), item.itemType(), item.unit(),
                    item.plantId(), item.leadTimeDays(), item.lotSizingPolicy(),
                    lotSize, moq, rounding, item.safetyStock(), item.setupGroup()));
        }
        return result;
    }

    /**
     * BOM 생성. <b>하위는 반드시 더 깊은 레벨에서만 고른다.</b>
     *
     * @return 얕은 경로와 깊은 경로에 동시 등장하도록 심은 자재 ID
     */
    private List<Long> generateBoms(long[][] idsByLevel, List<SeedRows.Bom> boms) {
        Set<String> edges = new LinkedHashSet<>();
        int deepest = spec.deepestLevel();

        for (int level = 0; level < deepest; level++) {
            for (long parentId : idsByLevel[level]) {
                int childCount = spec.minChildren()
                        + random.nextInt(spec.maxChildren() - spec.minChildren() + 1);
                int seq = 0;
                for (int c = 0; c < childCount; c++) {
                    int childLevel = level + 1 + random.nextInt(deepest - level);
                    long[] candidates = idsByLevel[childLevel];
                    long childId = candidates[random.nextInt(candidates.length)];

                    if (edges.add(parentId + ">" + childId)) {
                        boms.add(newBom(parentId, childId, seq++));
                    }
                }
            }
        }
        return seedMultiDepthItems(idsByLevel, boms, edges);
    }

    /**
     * 동일 자재를 얕은 경로와 깊은 경로에 동시에 등장시킨다.
     *
     * <p><b>LLC가 필요한 이유를 데이터로 만드는 자리다.</b> 최하위 자재를 레벨 0 완제품에
     * 직접 물리면, 그 자재는 깊이 1과 깊이 4 양쪽에 나타난다. LLC 없이 얕은 쪽에서
     * 소요량을 확정하면 깊은 쪽 소요를 놓친다.
     *
     * <p>랜덤 생성으로도 비슷한 구조가 나오지만, 반드시 나온다는 보장이 없어 명시적으로 심는다.
     */
    private List<Long> seedMultiDepthItems(long[][] idsByLevel, List<SeedRows.Bom> boms,
                                           Set<String> edges) {
        int deepest = spec.deepestLevel();
        long[] roots = idsByLevel[0];
        long[] deepItems = idsByLevel[deepest];

        int count = Math.min(MULTI_DEPTH_SEED_COUNT, Math.min(roots.length, deepItems.length));
        List<Long> seeded = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            long rootId = roots[i % roots.length];
            long deepId = deepItems[i];
            if (edges.add(rootId + ">" + deepId)) {
                boms.add(newBom(rootId, deepId, 900 + i));
                seeded.add(deepId);
            }
        }
        return List.copyOf(seeded);
    }

    private SeedRows.Bom newBom(long parentId, long childId, int seq) {
        BigDecimal qtyPerUnit = BigDecimal.valueOf(1 + random.nextInt(12));
        BigDecimal scrapRate = random.nextDouble() < SCRAP_RATE_RATIO
                ? BigDecimal.valueOf(random.nextInt(500), 4)   // 0.0000 ~ 0.0499
                : BigDecimal.ZERO;
        return new SeedRows.Bom(parentId, childId, qtyPerUnit, "EA", scrapRate, seq, today);
    }

    /**
     * 재고. 20%는 0으로 둔다 — 재고가 넉넉하면 순소요량이 전부 0이 되어
     * MRP 결과가 비어버리고, 그러면 아무것도 검증되지 않는다.
     */
    private List<SeedRows.Inventory> generateInventories(List<SeedRows.Item> items) {
        List<SeedRows.Inventory> inventories = new ArrayList<>(items.size());
        for (SeedRows.Item item : items) {
            BigDecimal onHand = random.nextDouble() < ZERO_STOCK_RATIO
                    ? BigDecimal.ZERO
                    : BigDecimal.valueOf(random.nextInt(5_000));
            inventories.add(new SeedRows.Inventory(
                    item.itemId(), spec.warehouseId(), onHand, today));
        }
        return inventories;
    }

    /** 입고예정은 일부 품목에만. 전부 있으면 순소요량이 또 0으로 몰린다. */
    private List<SeedRows.ScheduledReceipt> generateReceipts(List<SeedRows.Item> items) {
        List<SeedRows.ScheduledReceipt> receipts = new ArrayList<>();
        for (SeedRows.Item item : items) {
            if (random.nextDouble() >= 0.15) {
                continue;
            }
            receipts.add(new SeedRows.ScheduledReceipt(
                    item.itemId(),
                    today.plusDays(1 + random.nextInt(45)),
                    BigDecimal.valueOf(100L * (1 + random.nextInt(20))),
                    "ROH".equals(item.itemType()) ? "PO" : "WO",
                    "SEED-%d".formatted(item.itemId())));
        }
        return receipts;
    }

    /** 수요계획은 완제품(레벨 0)에만 붙는다. */
    private List<SeedRows.DemandPlan> generateDemandPlans(long[] rootIds) {
        List<SeedRows.DemandPlan> plans = new ArrayList<>();
        String yearMonth = "%d-%02d".formatted(today.getYear(), today.getMonthValue());
        String nextMonth = "%d-%02d".formatted(
                today.plusMonths(1).getYear(), today.plusMonths(1).getMonthValue());

        for (long itemId : rootIds) {
            plans.add(new SeedRows.DemandPlan(
                    1L, itemId, yearMonth,
                    BigDecimal.valueOf(1_000L * (1 + random.nextInt(10))), "CONFIRMED"));
            if (random.nextBoolean()) {
                plans.add(new SeedRows.DemandPlan(
                        1L, itemId, nextMonth,
                        BigDecimal.valueOf(1_000L * (1 + random.nextInt(10))), "DRAFT"));
            }
        }
        return plans;
    }

    private String itemTypeOf(int level) {
        if (level == 0) {
            return "FERT";
        }
        return level == spec.deepestLevel() ? "ROH" : "HALB";
    }

    private Integer leadTimeDays() {
        double roll = random.nextDouble();
        if (roll < NULL_LEAD_TIME_RATIO) {
            return null;                                  // ERR_SC_904 경로
        }
        if (roll < NULL_LEAD_TIME_RATIO + LONG_LEAD_TIME_RATIO) {
            return 30 + random.nextInt(30);               // ERR_SC_901 경로
        }
        return 1 + random.nextInt(14);
    }

    private String lotSizingPolicy() {
        return random.nextDouble() < 0.35 ? "FOQ" : "L4L";
    }

    private BigDecimal safetyStock() {
        return random.nextDouble() < 0.5
                ? BigDecimal.valueOf(50L * random.nextInt(10)) : BigDecimal.ZERO;
    }

}
