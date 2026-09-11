package com.madp.domain.scm.batch;

import org.springframework.batch.core.configuration.support.JdbcDefaultBatchConfiguration;
import org.springframework.boot.batch.autoconfigure.BatchTaskExecutor;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;

/**
 * 배치 인프라 설정 — 메타데이터 저장소와 실행기.
 *
 * <h2>이 설정이 없으면 재시작이 성립하지 않는다</h2>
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
 * <h2>{@code @Bean JobRepository}로는 대체되지 않는다</h2>
 * 이전에는 {@code jobRepository}라는 이름의 빈을 따로 정의해 자동 설정의 것을
 * 대체한다고 적었다. <b>대체가 아니라 충돌이었고, 앱이 뜨지 않았다.</b>
 *
 * <pre>
 * The bean 'jobRepository', defined in ... BatchAutoConfiguration$SpringBootBatchDefaultConfiguration,
 * could not be registered. A bean with that name has already been defined in ...
 * MrpJobRepositoryConfig and overriding is disabled.
 * </pre>
 *
 * <p>자동 설정의 저장소는 {@code @ConditionalOnMissingBean} 빈 메서드가 아니다.
 * {@code DefaultBatchConfiguration}을 상속한 설정 클래스가 통째로 등록되고, 그 안의
 * {@code jobRepository()}가 같은 이름으로 들어온다. 이름을 바꿔 피하면 더 나쁘다 —
 * {@code JobOperator}는 자기 설정 클래스의 메모리 저장소를 계속 쓰고, 우리 저장소는
 * 아무도 부르지 않는 빈이 된다.
 *
 * <p>{@code BatchAutoConfiguration}이 물러나는 조건은 둘뿐이다:
 * {@code DefaultBatchConfiguration} 빈이 있거나 {@code @EnableBatchProcessing}이
 * 붙어 있을 때. 그래서 이 클래스가 {@link JdbcDefaultBatchConfiguration}을 상속한다.
 * 저장소와 {@code JobOperator}가 같은 설정 클래스 안에서 만들어지므로 둘이 어긋날
 * 수 없다.
 *
 * <p>통합 테스트({@code IntegrationTestSupport})는 이 컨텍스트를 한 번도 띄워 본 적이
 * 없어서 이것을 못 잡았다 — Docker가 없어 실행되지 않았다.
 *
 * <h2>실행기를 여기서 넘기는 이유</h2>
 * 자동 설정이 물러나면 {@link BatchTaskExecutor}를 읽는 쪽도 함께 사라진다. 그
 * 애너테이션은 Boot 자동 설정만 보는 한정자다. 넘기지 않으면 부모의 기본값인
 * <b>{@code SyncTaskExecutor}로 조용히 돌아간다</b> — {@code MrpJobLauncher.launch()}가
 * {@code @Transactional} 안에서 MRP 전체를 끝까지 돌리고 나서야 {@code "STARTING"}을
 * 돌려준다. 예외도 경고도 없다. 그래서 {@link #getTaskExecutor()}에서 명시적으로 준다.
 *
 * <h2>{@code tablePrefix}에 스키마가 붙는 이유</h2>
 * V5는 배치 테이블을 {@code scm_db}에 만든다. 기본 접두사 {@code BATCH_}를 그대로
 * 두면 검색 경로에서 찾다 실패한다.
 *
 * <p>이 접두사는 시퀀스 이름에도 붙는다 — {@code tablePrefix + "JOB_INSTANCE_SEQ"}가
 * {@code scm_db.BATCH_JOB_INSTANCE_SEQ}가 되고, 이는 V5가 만든 이름과 같다.
 * <b>V5를 고치면 여기도 고쳐야 한다.</b>
 */
@Configuration
public class MrpJobRepositoryConfig extends JdbcDefaultBatchConfiguration {

    /**
     * V5가 만든 테이블·시퀀스의 접두사. 스키마까지 포함한다.
     *
     * <p>{@code app/src/main/resources/db/migration/V5__batch_metadata.sql}과
     * 반드시 같아야 한다.
     */
    private static final String TABLE_PREFIX = "scm_db.BATCH_";

    private final DataSource dataSource;
    private final PlatformTransactionManager transactionManager;
    private final TaskExecutor batchTaskExecutor;

    public MrpJobRepositoryConfig(DataSource dataSource,
                                  PlatformTransactionManager transactionManager,
                                  @BatchTaskExecutor TaskExecutor batchTaskExecutor) {
        this.dataSource = dataSource;
        this.transactionManager = transactionManager;
        this.batchTaskExecutor = batchTaskExecutor;
    }

    @Override
    protected DataSource getDataSource() {
        return dataSource;
    }

    @Override
    protected PlatformTransactionManager getTransactionManager() {
        return transactionManager;
    }

    @Override
    protected String getTablePrefix() {
        return TABLE_PREFIX;
    }

    /**
     * 방언 추론을 메타데이터 조회에 맡기지 않는다. 운영 DB는 PostgreSQL 하나뿐이고,
     * 추론에 맡기면 커넥션 풀이 프록시를 물고 있을 때 엉뚱한 값이 나올 수 있다.
     */
    @Override
    protected String getDatabaseType() {
        return "POSTGRES";
    }

    /** 위 "실행기를 여기서 넘기는 이유" 참고. */
    @Override
    protected TaskExecutor getTaskExecutor() {
        return batchTaskExecutor;
    }
}
