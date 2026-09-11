package com.madp.domain.scm.batch;

import org.springframework.boot.batch.autoconfigure.BatchTaskExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 배치 실행기.
 *
 * <h2>왜 필요한가 — 202가 거짓말이 되지 않으려면</h2>
 * Spring Batch의 {@code JobOperatorFactoryBean}은 <b>{@code SyncTaskExecutor}가
 * 기본값</b>이다. 그대로 두면 {@code jobOperator.start()}가 Job이 끝날 때까지 블록한다.
 *
 * <p>그러면 {@code POST /mrp/run}이 202를 돌려주면서도 실제로는 계산이 끝난 뒤에야
 * 응답한다. <b>"접수했습니다"라고 말하면서 몇 분을 붙잡고 있는 것</b>이고, HTTP 타임아웃도
 * 그대로 맞는다. 상태 조회 API를 만든 이유 자체가 사라진다.
 *
 * <p>생산계획 확정 트리거는 더 나쁘다 — 계획 하나 확정하는 요청이 MRP 전체를 기다린다.
 *
 * <p><b>빈을 만드는 것만으로는 쓰이지 않는다.</b> {@link BatchTaskExecutor}는 Boot의
 * 배치 자동 설정만 읽는 한정자인데, {@link MrpJobRepositoryConfig}가 그 자동 설정을
 * 물러나게 한다. 실제 연결은 {@code MrpJobRepositoryConfig.getTaskExecutor()}가 한다.
 *
 * <h2>왜 스레드 1개인가</h2>
 * MRP는 생산계획별 분산 락으로 중복 실행을 막는다. 같은 계획을 동시에 돌릴 수 없으므로
 * 스레드를 늘려도 <b>서로 다른 계획을 병렬로 돌릴 때만</b> 의미가 있는데, 그건 8월
 * 범위가 아니다. 오히려 늘리면 한 DB에 무거운 배치 여러 개가 동시에 붙는다.
 *
 * <p>큐를 두는 이유는 접수를 거절하지 않기 위해서다. 큐가 0이면 두 번째 요청이
 * {@code RejectedExecutionException}으로 튕기는데, 그건 락 충돌(409)과 구분되지 않는
 * 다른 종류의 실패다.
 *
 * <h2>graceful shutdown</h2>
 * 종료 시 진행 중인 Job을 기다린다. 중간에 끊으면 절반만 저장된 회차가 남고,
 * 그 회차는 {@code RUNNING}인 채로 영원히 떠 있는다.
 */
@Configuration
public class MrpBatchExecutorConfig {

    /** 동시 실행 Job 수. 분산 락이 같은 계획의 중복을 막으므로 1로 충분하다. */
    private static final int POOL_SIZE = 1;

    /** 대기열. 넘치면 접수가 거절되므로 하루 실행 횟수보다 넉넉히 잡는다. */
    private static final int QUEUE_CAPACITY = 50;

    /** 종료 시 진행 중인 Job을 기다리는 상한. MRP 한 회차보다 길어야 한다. */
    private static final int SHUTDOWN_WAIT_SECONDS = 600;

    @Bean
    @BatchTaskExecutor
    public TaskExecutor batchTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(POOL_SIZE);
        executor.setMaxPoolSize(POOL_SIZE);
        executor.setQueueCapacity(QUEUE_CAPACITY);
        executor.setThreadNamePrefix("mrp-batch-");

        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(SHUTDOWN_WAIT_SECONDS);

        executor.initialize();
        return executor;
    }
}
