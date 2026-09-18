package com.madp.domain.scm.application;

import com.madp.common.api.ProductionPlanQueryPort;
import com.madp.common.api.dto.ProductionPlanInfo;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.domain.scm.batch.MrpJobParameters;
import com.madp.domain.scm.domain.entity.MrpPlan;
import com.madp.domain.scm.domain.repository.MrpLock;
import com.madp.domain.scm.domain.repository.MrpPlanRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;

/**
 * MRP 배치 실행 접수. {@code POST /mrp/run}이 부른다.
 *
 * <h2>회차 헤더를 먼저 만든다</h2>
 * 명세서는 202와 함께 {@code mrpPlanId}를 돌려주라고 한다. 비동기 실행이므로 Job이
 * 시작하기 전에 회차가 존재해야 그 ID를 응답에 실을 수 있다.
 *
 * <p>부수 효과가 하나 더 있는데 <b>이쪽이 더 중요하다</b> — 회차 ID가 JobParameter가
 * 되면서 회차 하나가 JobInstance 하나에 대응한다. 재시작하면 같은 회차로 돌아오고,
 * 결과를 지우고 다시 쓰면 그만이다.
 *
 * <h2>락은 여기서 미리 확인만 한다</h2>
 * 실제로 잡는 것은 Step 안이다. 여기서 잡으면 Job이 비동기라 해제 시점을 알 수 없다.
 * 대신 접수 단계에서 확인해 두면 <b>이미 돌고 있는데 202를 돌려주는 일</b>을 막는다 —
 * 클라이언트가 두 번째 실행이 접수된 줄 알고 기다리게 된다.
 *
 * <p>확인과 실제 획득 사이에는 틈이 있으므로 Step의 획득 실패가 최종 방어선이다.
 * 여기 확인은 흔한 경우를 빠르게 거절하기 위한 것이지 보장이 아니다.
 *
 * <h2>트랜잭션 없이 돈다</h2>
 * 이전에는 {@code launch()} 전체가 {@code @Transactional}이었고, <b>MRP는 한 번도
 * 실행될 수 없었다.</b> Spring Batch가 기존 트랜잭션 안의 Job 생성을 거부한다.
 *
 * <pre>
 * IllegalStateException: Existing transaction detected in JobRepository.
 *   Please fix this and try again (e.g. remove @Transactional annotations from client).
 * </pre>
 *
 * <p>트랜잭션을 걷어내면 순서가 오히려 맞아진다. 회차 저장이 {@code jobOperator.start()}
 * <b>전에 커밋되어야</b> 한다 — Job은 다른 스레드에서 회차를 ID로 찾는데, 한
 * 트랜잭션으로 묶여 있으면 그 스레드가 아직 커밋되지 않은 회차를 못 찾을 수 있다.
 * 그래서 저장 → 시작 → 연결이 각자 따로 커밋된다.
 */
@Service
public class MrpJobLauncher {

    private static final Logger log = LoggerFactory.getLogger(MrpJobLauncher.class);

    private final JobOperator jobOperator;
    private final Job mrpCalculateJob;
    private final MrpPlanRepository mrpPlanRepository;
    private final ProductionPlanQueryPort productionPlanQueryPort;
    private final MrpLock lock;
    private final Clock clock;

    public MrpJobLauncher(JobOperator jobOperator,
                          Job mrpCalculateJob,
                          MrpPlanRepository mrpPlanRepository,
                          @UpstreamData ProductionPlanQueryPort productionPlanQueryPort,
                          MrpLock lock,
                          Clock clock) {
        this.jobOperator = jobOperator;
        this.mrpCalculateJob = mrpCalculateJob;
        this.mrpPlanRepository = mrpPlanRepository;
        this.productionPlanQueryPort = productionPlanQueryPort;
        this.lock = lock;
        this.clock = clock;
    }

    /**
     * 배치를 접수한다. <b>즉시 반환하며 계산을 기다리지 않는다.</b>
     *
     * @throws BusinessException 생산계획 없음(ERR_SC_060), 미확정(ERR_SC_061),
     *                           이미 실행 중(ERR_SC_062), 기간 오류(ERR_SC_066)
     */
    public MrpRunAccepted launch(long productionPlanId, LocalDate targetFrom,
                                 LocalDate targetTo) {
        validate(productionPlanId, targetFrom, targetTo);

        if (lock.isLocked(productionPlanId)) {
            throw new BusinessException(ErrorCode.ERR_SC_062)
                    .with("productionPlanId", productionPlanId);
        }

        MrpPlan plan = mrpPlanRepository.save(MrpPlan.start(
                productionPlanId, targetFrom, targetTo, Instant.now(clock)));

        JobParameters parameters = MrpJobParameters.of(
                plan.getId(), productionPlanId, targetFrom, targetTo);

        long jobExecutionId;
        try {
            jobExecutionId = jobOperator.start(mrpCalculateJob, parameters).getId();
        } catch (Exception e) {
            // 회차는 이미 커밋됐다. RUNNING인 채로 두면 영원히 떠 있으므로 FAILED로 닫는다 —
            // 위험도 조회는 FAILED를 건너뛴다. Job이 시작조차 못 했으니 경합할 쓰기도 없다
            plan.fail(Instant.now(clock));
            mrpPlanRepository.save(plan);
            // 응답에는 클래스 이름만 나간다. 원인을 여기서 남기지 않으면 어디에도 남지 않는다 —
            // 실제로 "IllegalStateException" 한 단어만 보고 원인을 찾아야 했다
            log.error("mrp batch launch failed: productionPlanId={}", productionPlanId, e);
            throw new BusinessException(ErrorCode.ERR_BATCH_006)
                    .with("productionPlanId", productionPlanId)
                    .with("cause", e.getClass().getSimpleName());
        }

        // save(plan)이 아니다 — Job이 이미 회차를 끝냈을 수 있다. 포트의 javadoc 참고
        mrpPlanRepository.linkJobExecution(plan.getId(), jobExecutionId);

        log.info("mrp batch accepted: planId={}, jobExecutionId={}",
                plan.getId(), jobExecutionId);

        return new MrpRunAccepted(jobExecutionId, plan.getId(), "STARTING");
    }

    private void validate(long productionPlanId, LocalDate targetFrom, LocalDate targetTo) {
        if (targetFrom.isAfter(targetTo)) {
            throw new BusinessException(ErrorCode.ERR_SC_066)
                    .with("targetFrom", targetFrom.toString())
                    .with("targetTo", targetTo.toString());
        }
        ProductionPlanInfo anchor = productionPlanQueryPort.findById(productionPlanId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_SC_060)
                        .with("productionPlanId", productionPlanId));

        if (!anchor.confirmed()) {
            throw new BusinessException(ErrorCode.ERR_SC_061)
                    .with("productionPlanId", productionPlanId);
        }
    }

    /**
     * 202 응답 본문.
     *
     * @param status 접수 시점의 상태. 실제 진행은 {@code GET /batch/jobs/{id}}로 본다
     */
    public record MrpRunAccepted(Long jobExecutionId, Long mrpPlanId, String status) {
    }
}
