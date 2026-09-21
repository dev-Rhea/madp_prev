package com.madp.migration;

import com.madp.support.IntegrationTestSupport;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.repository.support.ResourcelessJobRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 마이그레이션 검증.
 *
 * <p><b>이 클래스가 통과하면 애플리케이션이 뜬다.</b> 컨텍스트가 로드된다는 사실
 * 자체가 이미 두 가지를 증명한다 — Flyway V1~V7이 실제 PostgreSQL에서 돌았고,
 * {@code ddl-auto=validate}가 엔티티와 스키마의 일치를 인정했다.
 *
 * <p>나머지 단언은 <b>추론으로 쓴 타입이 실제로 그 타입인지</b>를 확인한다. V1은
 * Hibernate 방언 소스를 읽어 맞춘 것이지 실행해 본 것이 아니었다. validate가
 * 잡아주긴 하지만, 어느 컬럼이 왜 그 타입인지를 여기 못 박아 두면 나중에
 * 누군가 "TIMESTAMP면 되겠지" 하고 되돌리는 것을 막는다.
 */
@DisplayName("Flyway 마이그레이션 — 실제 PostgreSQL")
class SchemaMigrationTest extends IntegrationTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    private String columnType(String schema, String table, String column) {
        return jdbc.queryForObject("""
                SELECT CASE
                         WHEN data_type = 'character varying'
                           THEN 'varchar(' || character_maximum_length || ')'
                         WHEN data_type = 'numeric'
                           THEN 'numeric(' || numeric_precision || ',' || numeric_scale || ')'
                         ELSE data_type
                       END
                FROM information_schema.columns
                WHERE table_schema = ? AND table_name = ? AND column_name = ?
                """, String.class, schema, table, column);
    }

    @Nested
    @DisplayName("이력")
    class History {

        @Test
        @DisplayName("★ V1~V12가 전부 성공으로 적용됐다")
        void allMigrationsApplied() {
            List<String> versions = jdbc.queryForList(
                    "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank",
                    String.class);

            assertThat(versions).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12");
        }

        @Test
        @DisplayName("실패한 마이그레이션이 없다")
        void noFailures() {
            Integer failed = jdbc.queryForObject(
                    "SELECT count(*) FROM flyway_schema_history WHERE NOT success", Integer.class);

            assertThat(failed).isZero();
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"master_db", "demand_db", "production_db", "scm_db"})
        @DisplayName("도메인별 스키마가 만들어졌다")
        void schemasExist(String schema) {
            Integer count = jdbc.queryForObject(
                    "SELECT count(*) FROM information_schema.schemata WHERE schema_name = ?",
                    Integer.class, schema);

            assertThat(count).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("추론으로 쓴 타입")
    class InferredTypes {

        @ParameterizedTest(name = "{0}.{1}.{2} → {3}")
        @CsvSource({
                // Instant → TIMESTAMPTZ. 가장 틀리기 쉬운 지점이고 V4가 실제로 틀렸었다.
                // PostgreSQLDialect가 TIMESTAMP_UTC를 TIMESTAMP_WITH_TIMEZONE으로 보낸다
                "scm_db,        mrp_result,       created_at,  timestamp with time zone",
                "scm_db,        mrp_result,       updated_at,  timestamp with time zone",
                "production_db, production_order, created_at,  timestamp with time zone",

                // @JdbcTypeCode(LONG32VARCHAR) → TEXT.
                // @Lob String이었다면 oid가 되어 setString/getString이 둘 다 깨진다
                "scm_db,        mrp_pegging,      path,        text",
                "master_db,     variant,          option_json, text",

                // YearMonth → VARCHAR(7). 컨버터가 "2026-09" 형태로 쓴다
                "demand_db,     demand_plan,      year_month,  varchar(7)",

                // BigDecimal 저장 스케일 3. 쉼표가 CSV 구분자와 겹치므로 따옴표로 묶는다 —
                // 묶지 않았을 때는 기대값이 "numeric(15"로 잘려 실제로 처음 돌린 날 실패했다
                "scm_db,        mrp_result,       net_requirement, 'numeric(15,3)'"
        })
        @DisplayName("★ 방언 소스를 읽어 맞춘 타입이 실제와 같다")
        void typesMatchDialect(String schema, String table, String column, String expected) {
            assertThat(columnType(schema, table, column)).isEqualTo(expected);
        }

        @Test
        @DisplayName("path가 oid가 아니다 — @Lob이었다면 여기서 걸린다")
        void pathIsNotLargeObject() {
            assertThat(columnType("scm_db", "mrp_pegging", "path"))
                    .as("oid면 MrpBulkInsert의 setString과 조회의 getString이 둘 다 실패한다")
                    .isNotEqualTo("oid");
        }
    }

    @Nested
    @DisplayName("인덱스")
    class Indexes {

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
                "idx_item_type_plant", "idx_item_name",
                "idx_bom_parent", "idx_bom_child",
                "idx_sr_date", "idx_mrp_plan_started", "idx_mrp_result_release_date",
                "idx_mrp_result_cursor"
        })
        @DisplayName("V2·V3가 만든 인덱스가 존재한다")
        void indexExists(String name) {
            Integer count = jdbc.queryForObject(
                    "SELECT count(*) FROM pg_indexes WHERE indexname = ?", Integer.class, name);

            assertThat(count).as("%s", name).isEqualTo(1);
        }

        @Test
        @DisplayName("★ idx_bom_parent의 선두 컬럼이 parent_item_id다")
        void bomParentIndexLeadsWithParent() {
            String def = jdbc.queryForObject(
                    "SELECT indexdef FROM pg_indexes WHERE indexname = 'idx_bom_parent'",
                    String.class);

            assertThat(def)
                    .as("MRP가 매 회차 읽는 인덱스다. 선두가 다르면 스캔을 못 쓴다")
                    .contains("(parent_item_id");
        }
    }

    @Nested
    @DisplayName("배치 메타 테이블")
    class BatchMetadata {

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
                "batch_job_instance", "batch_job_execution", "batch_job_execution_params",
                "batch_step_execution", "batch_job_execution_context",
                "batch_step_execution_context"
        })
        @DisplayName("Batch 6 스키마가 scm_db에 있다")
        void batchTablesExist(String table) {
            Integer count = jdbc.queryForObject("""
                    SELECT count(*) FROM information_schema.tables
                    WHERE table_schema = 'scm_db' AND table_name = ?
                    """, Integer.class, table);

            assertThat(count).as("%s", table).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("배치 저장소가 실제로 DB를 쓰는가")
    class JobRepositoryIsPersistent {

        @Autowired
        private JobRepository jobRepository;

        @Test
        @DisplayName("★ ResourcelessJobRepository가 아니다 — 기본값이면 이력이 메모리에만 남는다")
        void isNotResourceless() {
            assertThat(jobRepository)
                    .as("Batch 6의 기본 저장소는 메모리다. 그대로 두면 V5 테이블을 "
                            + "아무도 쓰지 않고 재시작 근거가 프로세스와 함께 사라진다")
                    .isNotInstanceOf(ResourcelessJobRepository.class);
        }

        @Test
        @DisplayName("★ 저장한 실행 이력이 scm_db 테이블에 남는다")
        void writesThroughToTheDatabase() {
            JobParameters parameters = new JobParametersBuilder()
                    .addLong("probe", System.nanoTime())
                    .toJobParameters();

            JobInstance instance = jobRepository.createJobInstance("probe-job", parameters);
            JobExecution execution = jobRepository.createJobExecution(
                    instance, parameters, new ExecutionContext());

            Integer rows = jdbc.queryForObject("""
                    SELECT count(*) FROM scm_db.batch_job_execution
                    WHERE job_execution_id = ?
                    """, Integer.class, execution.getId());

            assertThat(rows)
                    .as("메타 테이블 접두사가 어긋나면 여기서 0이 나온다")
                    .isEqualTo(1);
        }
    }
}
