package com.madp.domain.production.batch;

import com.madp.domain.production.application.ProductionSequenceService;
import com.madp.domain.production.application.ProductionSequenceService.GenerateReport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

import java.time.LocalDate;

/**
 * 확정 생산계획을 생산순서로 펼친다.
 *
 * <p>Step 통계에 <b>셋업 전환 감소</b>를 남긴다. 배치가 몇 건을 썼는지만 남기면
 * 무엇이 나아졌는지 알 수 없고, 순서 최적화의 값어치는 건수가 아니라 그 숫자에 있다.
 */
public class ProductionSequenceTasklet implements Tasklet {

    private static final Logger log =
            LoggerFactory.getLogger(ProductionSequenceTasklet.class);

    private final ProductionSequenceService sequenceService;

    public ProductionSequenceTasklet(ProductionSequenceService sequenceService) {
        this.sequenceService = sequenceService;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        var parameters = chunkContext.getStepContext().getStepExecution().getJobParameters();

        long plantId = ProductionSequenceJobParameters.plantId(parameters);
        LocalDate planDate = ProductionSequenceJobParameters.planDate(parameters);

        GenerateReport report = sequenceService.generate(plantId, planDate);

        contribution.incrementWriteCount(report.orderCount());
        chunkContext.getStepContext().getStepExecution().getJobExecution()
                .getExecutionContext()
                .putInt(ProductionSequenceJobParameters.CTX_SETUP_CHANGES_AVOIDED,
                        report.totalSetupChangesAvoided());

        log.info("sequenced {} orders on {} lines for plant {} ({}), setup changes avoided: {}",
                report.orderCount(), report.lines().size(), plantId, planDate,
                report.totalSetupChangesAvoided());

        return RepeatStatus.FINISHED;
    }
}
