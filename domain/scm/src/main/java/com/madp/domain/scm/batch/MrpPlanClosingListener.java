package com.madp.domain.scm.batch;

import com.madp.domain.scm.domain.entity.MrpPlan;
import com.madp.domain.scm.domain.repository.MrpPlanRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;

import java.time.Clock;
import java.time.Instant;

/**
 * Job이 성공하지 못했는데 회차가 아직 {@code RUNNING}이면 {@code FAILED}로 닫는다.
 *
 * <h2>왜 여기인가</h2>
 * {@code MrpOrchestrator.run()}은 예외를 잡아 {@code plan.fail()}을 저장하고 다시 던졌다.
 * <b>그 저장은 한 번도 남은 적이 없다</b> — {@code run()} 전체가 한 트랜잭션이고, 다시
 * 던지는 순간 실패 표시까지 롤백된다. Tasklet으로 옮겨도 같다. Tasklet 자체가 Step
 * 트랜잭션 안에서 돈다. 실제로 계산이 실패한 회차가 Job은 {@code FAILED}인데 회차는
 * {@code RUNNING}인 채로 남았다.
 *
 * <p>실패만 {@code REQUIRES_NEW}로 따로 쓰는 것도 안 된다. 바깥 트랜잭션이
 * {@code reopen()}으로 같은 행을 이미 고쳐 락을 쥐고 있어서, 안쪽 UPDATE가 그 락을
 * 기다리고 바깥은 안쪽을 기다린다 — 자기 자신과 교착한다.
 *
 * <p>{@code afterJob}은 모든 Step 트랜잭션이 끝난 뒤에 돈다. 실패 경로가 계산 예외든
 * skip 상한이든 락 획득 실패든 여기 한 곳에서 닫힌다.
 *
 * <h2>{@code STOPPED}도 닫는다</h2>
 * 중지된 회차를 {@code RUNNING}으로 두면 위험도 조회가 볼 회차를 고를 때 걸리적거린다.
 * 재시작하면 {@code MrpPlan.reopen()}이 다시 {@code RUNNING}으로 연다.
 */
public class MrpPlanClosingListener implements JobExecutionListener {

    private static final Logger log = LoggerFactory.getLogger(MrpPlanClosingListener.class);

    private final MrpPlanRepository mrpPlanRepository;
    private final Clock clock;

    public MrpPlanClosingListener(MrpPlanRepository mrpPlanRepository, Clock clock) {
        this.mrpPlanRepository = mrpPlanRepository;
        this.clock = clock;
    }

    @Override
    public void afterJob(JobExecution jobExecution) {
        if (jobExecution.getStatus() == BatchStatus.COMPLETED) {
            return;
        }
        long mrpPlanId = MrpJobParameters.mrpPlanId(jobExecution.getJobParameters());

        mrpPlanRepository.findById(mrpPlanId)
                .filter(plan -> !plan.getStatus().isFinished())
                .ifPresent(plan -> close(plan, jobExecution));
    }

    private void close(MrpPlan plan, JobExecution jobExecution) {
        plan.fail(Instant.now(clock));
        mrpPlanRepository.save(plan);
        log.warn("mrp plan {} closed as FAILED: job execution {} ended {}",
                plan.getId(), jobExecution.getId(), jobExecution.getStatus());
    }
}
