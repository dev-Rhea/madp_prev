package com.madp.domain.scm.batch;

import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.repository.support.JdbcJobRepositoryFactoryBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;

/**
 * 배치 메타데이터 저장소.
 *
 * <h2>이 빈이 없으면 재시작이 성립하지 않는다</h2>
 * Spring Batch 6의 {@code DefaultBatchConfiguration}은 기본으로
 * <b>{@code ResourcelessJobRepository}</b>를 준다. 이름 그대로 아무 데도 쓰지 않는
 * 메모리 구현이다. Boot 4.1의 자동 설정도 이것을 그대로 쓴다 — 실행기와
 * 파라미터 변환기만 갈아 끼울 뿐이다.
 *
 * <p>그대로 두면 이렇게 된다.
 *
 * <ul>
 *   <li>V5가 만든 배치 메타 테이블을 <b>아무도 쓰지 않는다.</b></li>
 *   <li>프로세스가 죽으면 진행 이력이 사라진다. <b>"멈춘 지점부터 재시작"이
 *       불가능해진다</b> — 재시작할 근거가 메모리에만 있었기 때문이다.</li>
 *   <li>{@code mrpPlanId}를 식별 파라미터로 두고 {@code RunIdIncrementer}를 일부러
 *       쓰지 않은 설계 전체가 무의미해진다. 같은 회차를 두 번 돌렸는지 판단할
 *       기록이 남지 않는다.</li>
 *   <li>{@code GET /api/v1/batch/jobs/**}가 <b>재기동 직후 빈 목록</b>을 준다.</li>
 * </ul>
 *
 * <p>Batch 5까지는 Boot가 {@code spring.batch.jdbc.*}로 이것을 대신 해줬다.
 * <b>Boot 4.1에는 그 프로퍼티가 없다</b> — {@code BatchProperties}에 남은 것은
 * {@code job.enabled}와 {@code job.name} 둘뿐이다. 그래서 직접 만든다.
 *
 * <h2>{@code tablePrefix}에 스키마가 붙는 이유</h2>
 * V5는 배치 테이블을 {@code scm_db}에 만든다. 기본 접두사 {@code BATCH_}를 그대로
 * 두면 검색 경로에서 찾다 실패한다.
 *
 * <p>이 접두사는 시퀀스 이름에도 붙는다 — {@code tablePrefix + "JOB_INSTANCE_SEQ"}가
 * {@code scm_db.BATCH_JOB_INSTANCE_SEQ}가 되고, 이는 V5가 만든 이름과 같다.
 * <b>V5를 고치면 여기도 고쳐야 한다.</b>
 *
 * <h2>{@code JobRepositoryFactoryBean}이 아닌 이유</h2>
 * Batch 6에서 {@code @Deprecated(forRemoval = true)}가 됐다. JDBC 구현은
 * {@link JdbcJobRepositoryFactoryBean}으로 이름이 갈렸다.
 */
@Configuration
public class MrpJobRepositoryConfig {

    /**
     * V5가 만든 테이블·시퀀스의 접두사. 스키마까지 포함한다.
     *
     * <p>{@code app/src/main/resources/db/migration/V5__batch_metadata.sql}과
     * 반드시 같아야 한다.
     */
    private static final String TABLE_PREFIX = "scm_db.BATCH_";

    /**
     * 자동 설정의 {@code ResourcelessJobRepository}를 대체한다.
     *
     * <p>{@code @ConditionalOnMissingBean}이 아니라 그냥 정의한다 — 이 저장소가
     * 없으면 배치 기능이 성립하지 않으므로 선택지로 두면 안 된다.
     */
    @Bean
    public JobRepository jobRepository(DataSource dataSource,
                                       PlatformTransactionManager transactionManager)
            throws Exception {

        JdbcJobRepositoryFactoryBean factory = new JdbcJobRepositoryFactoryBean();
        factory.setDataSource(dataSource);
        factory.setTransactionManager(transactionManager);
        factory.setTablePrefix(TABLE_PREFIX);

        // 방언 추론을 메타데이터 조회에 맡기지 않는다. 운영 DB는 PostgreSQL 하나뿐이고,
        // 추론에 맡기면 커넥션 풀이 프록시를 물고 있을 때 엉뚱한 값이 나올 수 있다
        factory.setDatabaseType("POSTGRES");

        factory.afterPropertiesSet();
        return factory.getObject();
    }
}
