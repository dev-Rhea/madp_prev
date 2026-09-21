package com.madp.config;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.output.MigrateResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;

/**
 * 모놀리식이 마이그레이션 이력 둘을 차례로 돌린다.
 *
 * <ol>
 *   <li>{@code db/migration} — 모놀리식 이력(V1~). 이력 테이블은 {@code public}</li>
 *   <li>{@code db/master} — master 서비스 이력. 이력 테이블은 {@code master_db}.
 *       master-service가 자기 DB에 돌리는 것과 같은 파일이다</li>
 * </ol>
 *
 * <h2>왜 둘인가</h2>
 * master-service가 자기 DB를 가지면서 master_db의 변경은 {@code db/master}로만 들어간다.
 * master가 같은 프로세스에 있는 모놀리식(기본 모드)도 그 변경을 받아야 하므로 같은 이력을
 * 여기서도 돌린다. {@code db/master}의 V1은 모놀리식 이력이 이미 만든 master_db와 같은
 * 모양이라 baseline으로 건너뛰고, V2부터 적용된다.
 *
 * <h2>master가 원격이면 돌리지 않는다</h2>
 * {@code madp.master.remote=true}면 master_db의 주인은 master-service다. 모놀리식 DB의
 * master_db는 모놀리식 이력 V1이 만든 빈 껍데기로 남고, 아무도 읽지 않는다
 * (엔티티·저장소도 스캔에서 빠진다 — {@code RemoteMasterConfig}).
 *
 * <p>Boot는 이 전략을 Flyway 빈이 만들어진 자리에서 부른다 — JPA가 스키마를 검증하기 전이다.
 */
@org.springframework.context.annotation.Configuration
public class MasterSchemaMigrations {

    private static final Logger log = LoggerFactory.getLogger(MasterSchemaMigrations.class);

    public static final String LOCATION = "classpath:db/master";
    public static final String SCHEMA = "master_db";

    @Bean
    public FlywayMigrationStrategy flywayMigrationStrategy(
            @Value("${madp.master.remote:false}") boolean masterRemote) {
        return flyway -> {
            flyway.migrate();
            if (masterRemote) {
                log.info("master is remote: skipping {} (master-service owns {})", LOCATION, SCHEMA);
                return;
            }
            MigrateResult result = migrateMaster(flyway.getConfiguration());
            log.info("{}: {} migration(s) applied to {}", LOCATION, result.migrationsExecuted, SCHEMA);
        };
    }

    /**
     * 모놀리식 설정(데이터소스·검증 옵션)을 그대로 쓰고 위치·스키마·baseline만 바꾼다.
     */
    public static MigrateResult migrateMaster(Configuration monolith) {
        return Flyway.configure(monolith.getClassLoader())
                .configuration(monolith)
                .locations(LOCATION)
                .defaultSchema(SCHEMA)
                .schemas(SCHEMA)
                .baselineOnMigrate(true)
                .baselineVersion("1")
                .load()
                .migrate();
    }
}
