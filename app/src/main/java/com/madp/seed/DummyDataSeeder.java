package com.madp.seed;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.time.Clock;
import java.time.LocalDate;

/**
 * 더미 데이터 적재 실행기.
 *
 * <pre>
 * ./gradlew bootRun --args='--spring.profiles.active=local,seed --seed.scale=0.1'
 * </pre>
 *
 * <p><b>{@code @Profile("seed")}로 격리한다.</b> 운영 프로파일에서 절대 돌면 안 된다 —
 * 실 데이터 위에 10만 건을 덮어쓰는 사고는 되돌릴 수 없다.
 *
 * <p><b>기존 데이터를 지우고 넣는다.</b> 두 번 실행하면 UNIQUE 제약에 걸리거나 수량이
 * 두 배가 된다. 시드는 "이 상태로 만든다"는 뜻이지 "추가한다"가 아니다.
 */
@Component
@Profile("seed")
public class DummyDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DummyDataSeeder.class);

    /** 삭제 순서. 참조 방향의 역순이어야 한다. */
    private static final String[] TABLES_IN_DELETE_ORDER = {
            "scm_db.item_llc",
            "scm_db.scheduled_receipt",
            "scm_db.inventory",
            "demand_db.demand_plan",
            "master_db.bom",
            "master_db.item"
    };

    private final DataSource dataSource;
    private final Clock clock;
    private final double scale;
    private final long randomSeed;
    private final int maxChildren;

    /**
     * @param maxChildren 부모당 하위 품목 수 상한. 기본값(8)이면 전체 규모에서 BOM이
     *                    약 33만 건이다. 계획서의 50만을 맞추려면
     *                    {@code --seed.max-children=14}로 올린다
     */
    public DummyDataSeeder(DataSource dataSource,
                           Clock clock,
                           @Value("${seed.scale:0.1}") double scale,
                           @Value("${seed.random-seed:42}") long randomSeed,
                           @Value("${seed.max-children:8}") int maxChildren) {
        this.dataSource = dataSource;
        this.clock = clock;
        this.scale = scale;
        this.randomSeed = randomSeed;
        this.maxChildren = maxChildren;
    }

    @Override
    public void run(ApplicationArguments args) {
        LocalDate today = LocalDate.now(clock);
        SeedSpec spec = new SeedSpec(scale, randomSeed, SeedSpec.FULL_LEVEL_COUNTS,
                SeedSpec.DOC_MIN_CHILDREN, maxChildren, 1L, 1L);

        log.info("seeding start: scale={}, items={}", scale, spec.totalItems());
        long startedAt = System.currentTimeMillis();

        SeedRows.DataSet data = new DummyDataGenerator(spec, today).generate();
        SeedDataWriter writer = new SeedDataWriter(new CopyBulkWriter(dataSource), dataSource);

        writer.truncate(TABLES_IN_DELETE_ORDER);
        writer.write(data);

        log.info("seeding done in {} ms — items={}, boms={}, inventories={}, receipts={}, "
                        + "demandPlans={}, multiDepthItems={}",
                System.currentTimeMillis() - startedAt,
                data.items().size(), data.boms().size(), data.inventories().size(),
                data.scheduledReceipts().size(), data.demandPlans().size(),
                data.seededCases().multiDepthItemIds().size());

        log.info("seeded cases — zeroStock={}, longLeadTime={}, nullLeadTime={}, "
                        + "lotSizing={}, scrapRate={}",
                data.seededCases().zeroStockItems(),
                data.seededCases().longLeadTimeItems(),
                data.seededCases().nullLeadTimeItems(),
                data.seededCases().lotSizingItems(),
                data.seededCases().scrapRateItems());
    }
}
