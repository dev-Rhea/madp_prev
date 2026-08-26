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
import org.springframework.transaction.annotation.Transactional;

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
                          ProductionPlanQueryPort productionPlanQueryPort,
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
    @Transactional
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

        try {
            long jobExecutionId = jobOperator.start(mrpCalculateJob, parameters).getId();
            plan.linkJobExecution(jobExecutionId);
            mrpPlanRepository.save(plan);

            log.info("mrp batch accepted: planId={}, jobExecutionId={}",
                    plan.getId(), jobExecutionId);

            return new MrpRunAccepted(jobExecutionId, plan.getId(), "STARTING");
        } catch (Exception e) {
            // 접수에 실패했으면 회차도 남기지 않는다. RUNNING인 채로 영원히 떠 있으면
            // 위험도 조회가 볼 회차를 고를 때 걸리적거린다
            plan.fail(Instant.now(clock));
            mrpPlanRepository.save(plan);
            throw new BusinessException(ErrorCode.ERR_BATCH_006)
                    .with("productionPlanId", productionPlanId)
                    .with("cause", e.getClass().getSimpleName());
        }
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
