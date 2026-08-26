package com.madp.domain.scm.batch;

import com.madp.domain.scm.application.LlcRecalculationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

/**
 * Low-Level Code 재계산 Step.
 *
 * <p><b>계산 Step에서 분리한 이유.</b> 이건 MRP 계산과 달리 독립적으로 의미가 있고,
 * dirty 플래그가 없으면 통째로 건너뛸 수 있다. 앞 Step으로 빼두면 재시작 시 여기부터
 * 다시 돌지 않아도 되고, 상태 조회에서 "LLC 때문에 오래 걸렸는지"가 따로 보인다.
 *
 * <p>낡은 LLC로 MRP를 돌리면 처리 순서가 틀어져 동일 자재의 소요가 얕은 레벨에서
 * 확정된다 — 예외 없이 조용히 틀리는 종류의 오류다.
 */
public class LlcRecalculateTasklet implements Tasklet {

    private static final Logger log = LoggerFactory.getLogger(LlcRecalculateTasklet.class);

    private final LlcRecalculationService llcService;

    public LlcRecalculateTasklet(LlcRecalculationService llcService) {
        this.llcService = llcService;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        boolean stale = llcService.needsRecalculation();

        if (stale) {
            log.info("LLC is stale — recalculating");
            llcService.recalculate();
        }

        chunkContext.getStepContext().getStepExecution().getJobExecution()
                .getExecutionContext()
                .put(MrpJobParameters.CTX_LLC_RECALCULATED, stale);

        return RepeatStatus.FINISHED;
    }
}
