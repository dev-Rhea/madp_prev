package com.madp.migration;

import com.madp.config.MasterSchemaMigrations;
import com.madp.support.IntegrationTestSupport;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * master 서비스 이력({@code db/master})이 모놀리식 이력이 만든 master_db와 같은 곳에
 * 도착하는지. 두 경로가 갈라지면 master-service DB와 모놀리식 DB의 스키마가 달라지고,
 * 같은 엔티티가 한쪽에서만 검증을 통과한다.
 */
@DisplayName("master 이력 — 자기 DB에 돌려도, 모놀리식 위에 돌려도 같은 스키마")
class MasterSchemaMigrationTest extends IntegrationTestSupport {

    private static final String FRESH_DB = "madp_master_it";

    /** 순서와 무관한 스키마 모양 — 컬럼 · 제약 · 인덱스 · identity. */
    private static final String SHAPE = """
            SELECT 'col ' || table_name || '.' || column_name || ' ' || data_type
                   || coalesce('(' || character_maximum_length || ')', '')
                   || coalesce('(' || numeric_precision || ',' || numeric_scale || ')', '')
                   || ' null=' || is_nullable || ' def=' || coalesce(column_default, '-')
                   || ' id=' || is_identity || coalesce('/' || identity_generation, '') AS line
            FROM information_schema.columns
            WHERE table_schema = 'master_db' AND table_name <> 'flyway_schema_history'
            UNION ALL
            SELECT 'con ' || conrelid::regclass::text || ' ' || contype::text || ' '
                   || pg_get_constraintdef(oid)
            FROM pg_constraint
            WHERE connamespace = 'master_db'::regnamespace
              AND conrelid::regclass::text NOT LIKE '%flyway%'
            UNION ALL
            SELECT 'idx ' || indexname || ' ' || indexdef
            FROM pg_indexes
            WHERE schemaname = 'master_db' AND tablename <> 'flyway_schema_history'
            ORDER BY 1
            """;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("모놀리식은 master 이력을 V1에서 baseline하고 이어 돌린다")
    void monolithBaselinesMasterHistory() {
        List<Map<String, Object>> history = jdbc.queryForList(
                "SELECT version, type FROM master_db.flyway_schema_history ORDER BY installed_rank");

        assertThat(history).isNotEmpty();
        assertThat(history.getFirst())
                .as("V1은 모놀리식 이력이 이미 만든 것이다 — 다시 돌리면 CREATE TABLE이 충돌한다")
                .containsEntry("version", "1")
                .containsEntry("type", "BASELINE");
    }

    @Test
    @DisplayName("★ 빈 DB에 master 이력만 돌린 스키마 = 모놀리식 이력이 만든 master_db")
    void freshMasterDatabaseMatchesMonolith() {
        jdbc.execute("DROP DATABASE IF EXISTS " + FRESH_DB);
        jdbc.execute("CREATE DATABASE " + FRESH_DB);
        DriverManagerDataSource fresh = new DriverManagerDataSource(
                jdbcUrl().replace("/madp?", "/" + FRESH_DB + "?"), "madp", "madp");

        MigrateResult result = Flyway.configure()
                .dataSource(fresh)
                .locations(MasterSchemaMigrations.LOCATION)
                .defaultSchema(MasterSchemaMigrations.SCHEMA)
                .schemas(MasterSchemaMigrations.SCHEMA)
                .load()
                .migrate();

        assertThat(result.success).isTrue();
        List<String> expected = jdbc.queryForList(SHAPE, String.class);
        List<String> actual = new JdbcTemplate(fresh).queryForList(SHAPE, String.class);
        assertThat(expected).as("모놀리식 master_db를 읽지 못했다").hasSizeGreaterThan(100);
        assertThat(actual).containsExactlyElementsOf(expected);
    }
}
