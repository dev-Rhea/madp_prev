package com.madp.domain.scm.batch;

import com.madp.domain.scm.application.LlcRecalculationService;
import com.madp.domain.scm.application.MrpOrchestrator;
import com.madp.domain.scm.domain.repository.MrpLock;
import com.madp.domain.scm.domain.repository.MrpPlanRepository;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;

/**
 * {@code mrpCalculateJob} 구성.
 *
 * <pre>
 *   llcRecalculateStep  →  mrpCalculateStep
 *   (dirty면 전량 재계산)   (전개 · 순소요 · 저장)
 * </pre>
 *
 * <h2>Step이 둘뿐인 이유</h2>
 * Todo는 {@code BomExplosionStep}과 {@code NetRequirementStep}을 나누자고 적었지만
 * 그 둘은 분리할 수 없다. <b>순소요량이 전개 여부를 결정하기 때문이다</b> — 재고로
 * 충당되면 하위로 내려가지 않으므로 "전개를 끝내고 순소요를 계산한다"는 순서가 성립하지
 * 않는다. 억지로 나누면 중간 소요 상태를 저장했다 되읽어야 하고, 그 비용이 계산보다 크다.
 *
 * <p>분리할 수 있는 것은 LLC 재계산뿐이라 그것만 앞 Step으로 뺐다.
 *
 * <h2>왜 청크가 아닌가</h2>
 * MRP는 그래프 알고리즘이지 스트림이 아니다. 자세한 이유는
 * {@link MrpCalculateTasklet} 주석에 있다. Spring Batch를 쓰는 이유는 청크 처리가 아니라
 * <b>실행 이력·재시작·상태 조회</b>다.
 *
 * <h2>재시도를 붙이지 않았다</h2>
 * Tasklet에 재시도를 걸면 <b>계산 오류까지 세 번 반복</b>한다. MRP가 실패하는 이유는
 * 대개 기준정보 결손이고, 그건 다시 돌려도 같은 결과다. 일시적 장애(커넥션 끊김)는
 * 회차를 다시 시작하는 것이 맞고 그 수단이 restart API다.
 *
 * <p>{@link MrpAlreadyRunningException}은 특히 재시도하면 안 된다 — 앞 실행이 끝날
 * 때까지 무의미하게 반복하며 락만 두드린다.
 */
@Configuration
public class MrpJobConfig {

    @Bean
    public Job mrpCalculateJob(JobRepository jobRepository,
                               Step llcRecalculateStep,
                               Step mrpCalculateStep,
                               MrpPlanRepository mrpPlanRepository,
                               Clock clock) {
        return new JobBuilder(MrpJobParameters.JOB_NAME, jobRepository)
                // RunIdIncrementer를 쓰지 않는다 — 회차 ID가 곧 JobInstance 식별자이며,
                // run.id를 올리면 재시작이라는 개념이 사라진다
                .listener(new MrpPlanClosingListener(mrpPlanRepository, clock))
                .start(llcRecalculateStep)
                .next(mrpCalculateStep)
                .build();
    }

    @Bean
    public Step llcRecalculateStep(JobRepository jobRepository,
                                   PlatformTransactionManager transactionManager,
                                   LlcRecalculationService llcService) {
        return new StepBuilder("llcRecalculateStep", jobRepository)
                .tasklet(new LlcRecalculateTasklet(llcService), transactionManager)
                .build();
    }

    @Bean
    public Step mrpCalculateStep(JobRepository jobRepository,
                                 PlatformTransactionManager transactionManager,
                                 MrpOrchestrator orchestrator,
                                 MrpLock lock,
                                 MrpBatchProperties properties) {
        return new StepBuilder("mrpCalculateStep", jobRepository)
                .tasklet(new MrpCalculateTasklet(orchestrator, lock, properties),
                        transactionManager)
                .build();
    }
}
