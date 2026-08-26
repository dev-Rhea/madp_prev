package com.madp.domain.scm.batch;

import com.madp.domain.scm.application.MrpOrchestrator;
import com.madp.domain.scm.application.MrpOrchestrator.MrpRunCommand;
import com.madp.domain.scm.application.MrpOrchestrator.MrpRunResult;
import com.madp.domain.scm.domain.repository.MrpLock;
import com.madp.domain.scm.domain.vo.MrpLine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

import java.time.LocalDate;

/**
 * MRP 계산 Step.
 *
 * <h2>왜 Tasklet인가 — chunk가 아니라</h2>
 * chunk 지향 처리는 <b>항목이 서로 독립일 때</b> 성립한다. 읽고, 처리하고, 묶어서 쓴다.
 * MRP는 그렇지 않다.
 *
 * <ul>
 *   <li>레벨 N의 소요는 레벨 N−1의 <b>계산 결과</b>에서 나온다. 미리 읽을 수 없다</li>
 *   <li>같은 자재가 여러 경로에서 오면 합산해야 한다. 청크 경계에서 끊으면 합산이 깨진다</li>
 *   <li>순소요가 0이면 하위로 내려가지 않는다. 다음 항목이 무엇인지가 계산에 달려 있다</li>
 * </ul>
 *
 * <p>이걸 억지로 ItemReader로 만들면 중간 상태를 어딘가에 저장하고 되읽어야 하는데,
 * 그 비용이 계산 자체보다 크다. <b>그래프 알고리즘이지 스트림이 아니다.</b>
 *
 * <p>계획서 Todo는 {@code BomExplosionStep}과 {@code NetRequirementStep}을 나누자고
 * 적었지만, 위 이유로 둘은 분리할 수 없다 — 순소요량이 전개 여부를 결정하므로 한 루프
 * 안에서 번갈아 일어난다. 대신 분리 가능한 LLC 재계산만 앞 Step으로 뺐다.
 *
 * <h2>락은 Step 안에서 잡고 푼다</h2>
 * Job 밖에서 잡으면 배치가 죽었을 때 해제 코드가 돌지 않는다. {@code finally}에 두어야
 * 예외 경로에서도 풀린다. 그래도 프로세스가 강제 종료되면 못 푸는데, 그건 TTL이 맡는다.
 */
public class MrpCalculateTasklet implements Tasklet {

    private static final Logger log = LoggerFactory.getLogger(MrpCalculateTasklet.class);

    private final MrpOrchestrator orchestrator;
    private final MrpLock lock;
    private final MrpBatchProperties properties;

    public MrpCalculateTasklet(MrpOrchestrator orchestrator, MrpLock lock,
                               MrpBatchProperties properties) {
        this.orchestrator = orchestrator;
        this.lock = lock;
        this.properties = properties;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        var parameters = chunkContext.getStepContext().getStepExecution()
                .getJobParameters();

        long mrpPlanId = MrpJobParameters.mrpPlanId(parameters);
        long productionPlanId = MrpJobParameters.productionPlanId(parameters);
        LocalDate from = MrpJobParameters.targetFrom(parameters);
        LocalDate to = MrpJobParameters.targetTo(parameters);

        String token = lock.acquire(productionPlanId, properties.lockTtl());
        if (token == null) {
            throw new MrpAlreadyRunningException(productionPlanId);
        }

        try {
            MrpRunResult result = orchestrator.run(
                    new MrpRunCommand(productionPlanId, from, to).withPlan(mrpPlanId));

            recordCounts(contribution, chunkContext, result);
            enforceSkipLimit(result);
            return RepeatStatus.FINISHED;
        } finally {
            lock.release(productionPlanId, token);
        }
    }

    /**
     * skip 건수를 Step에 반영한다.
     *
     * <p><b>MRP의 skip은 프레임워크가 잡는 예외가 아니다.</b> 리드타임이 비어 있어 계산을
     * 못 한 품목은 예외를 던지지 않고 {@code ERR_SC_904}를 달아 결과 행으로 남는다.
     * 계산 실패가 아니라 계산 결과이기 때문이다. 그래서 Spring Batch의 {@code SkipPolicy}
     * 대신 도메인이 세고, 여기서 Step 통계로 옮긴다 — 상태 조회 API가 읽는 값이다.
     */
    private void recordCounts(StepContribution contribution, ChunkContext chunkContext,
                              MrpRunResult result) {
        int skipped = (int) result.calculation().lines().stream()
                .filter(MrpLine::isSkipped)
                .count();

        contribution.incrementWriteCount(result.summary().resultCount());
        for (int i = 0; i < skipped; i++) {
            contribution.incrementWriteSkipCount();
        }

        ExecutionContext context = chunkContext.getStepContext().getStepExecution()
                .getJobExecution().getExecutionContext();
        context.putInt(MrpJobParameters.CTX_RESULT_COUNT, result.summary().resultCount());
        context.putInt(MrpJobParameters.CTX_EXCEPTION_COUNT, result.summary().exceptionCount());
        context.putInt(MrpJobParameters.CTX_SKIPPED_COUNT, skipped);

        log.info("mrp calculated: planId={}, results={}, skipped={}, exceptions={}",
                result.mrpPlanId(), result.summary().resultCount(), skipped,
                result.summary().exceptionCount());
    }

    /**
     * skip이 상한을 넘으면 실패시킨다.
     *
     * <p>기준정보 구멍이 100개를 넘는 계획은 "일부 결손"이 아니라 못 쓰는 계획이다.
     * COMPLETED로 내보내면 계획자가 그걸 믿고 발주한다.
     */
    private void enforceSkipLimit(MrpRunResult result) {
        int skipped = (int) result.calculation().lines().stream()
                .filter(MrpLine::isSkipped)
                .count();

        if (properties.exceedsSkipLimit(skipped)) {
            throw new MrpSkipLimitExceededException(skipped, properties.skipLimit());
        }
    }
}
