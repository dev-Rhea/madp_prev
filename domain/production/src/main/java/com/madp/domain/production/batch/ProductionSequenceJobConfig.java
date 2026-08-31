package com.madp.domain.production.batch;

import com.madp.domain.production.application.ProductionSequenceService;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * {@code productionSequenceGenerateJob} 구성.
 *
 * <p>Step 하나짜리 Tasklet이다. MRP와 달리 계산이 라인별로 <b>독립</b>이라 청크로 나눌
 * 여지는 있지만, 하루치가 수백 건 규모라 청크가 해결할 문제가 없다. Spring Batch를
 * 쓰는 이유는 <b>매일 02:00 실행 이력이 남고 실패 시 재시작이 되는 것</b>이다.
 *
 * <p>MRP와 같은 이유로 {@code RunIdIncrementer}를 쓰지 않는다 — {@code (plantId, planDate)}
 * 가 식별 파라미터라 하루치가 JobInstance 하나에 대응하고, 재시작이 같은 날짜로 돌아온다.
 * 재실행하면 그 라인·일자의 오더를 지우고 다시 만든다.
 */
@Configuration
public class ProductionSequenceJobConfig {

    public static final String JOB_NAME = "productionSequenceGenerateJob";

    @Bean
    public Job productionSequenceGenerateJob(JobRepository jobRepository,
                                             Step productionSequenceStep) {
        return new JobBuilder(JOB_NAME, jobRepository)
                .start(productionSequenceStep)
                .build();
    }

    @Bean
    public Step productionSequenceStep(JobRepository jobRepository,
                                       PlatformTransactionManager transactionManager,
                                       ProductionSequenceService sequenceService) {
        return new StepBuilder("productionSequenceStep", jobRepository)
                .tasklet(new ProductionSequenceTasklet(sequenceService), transactionManager)
                .build();
    }
}
