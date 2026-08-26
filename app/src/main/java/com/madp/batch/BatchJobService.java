package com.madp.batch;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 배치 실행 상태 조회·중단·재시작. API 명세서 5장.
 *
 * <p><b>비동기 배치에서 상태 조회는 선택이 아니다.</b> 202만 돌려주고 조회 수단이 없으면
 * 클라이언트는 작업이 끝났는지, 실패했는지, 아직 도는지 알 방법이 없다.
 *
 * <p>Spring Batch 메타 테이블을 읽을 뿐 자체 상태를 들지 않는다. 상태를 따로 관리하면
 * 프레임워크가 아는 사실과 우리가 아는 사실이 갈라진다.
 */
@Service
public class BatchJobService {

    private static final Logger log = LoggerFactory.getLogger(BatchJobService.class);

    /** 이력 조회 상한. 운영자가 훑는 목록이라 페이징 없이 상한만 둔다. */
    private static final int MAX_HISTORY = 200;

    private final JobRepository jobRepository;
    private final JobOperator jobOperator;

    public BatchJobService(JobRepository jobRepository, JobOperator jobOperator) {
        this.jobRepository = jobRepository;
        this.jobOperator = jobOperator;
    }

    /**
     * @throws BusinessException 실행 정보 없음 (ERR_BATCH_001)
     */
    public BatchJobDetail find(long jobExecutionId) {
        return BatchJobDetail.from(load(jobExecutionId));
    }

    /**
     * 실행 이력.
     *
     * <p>{@code JobRepository}는 이름으로만 찾을 수 있어 <b>기간·상태 필터는 읽어온 뒤
     * 거른다.</b> 이력은 회차 수만큼이라 규모가 작고, 커지면 그때 메타 테이블을 직접
     * 조회하는 쪽으로 바꾼다.
     */
    public List<BatchJobSummary> search(String jobName, String status,
                                        LocalDate from, LocalDate to) {
        List<String> names = jobName != null
                ? List.of(jobName)
                : jobRepository.getJobNames();

        List<BatchJobSummary> found = new ArrayList<>();
        for (String name : names) {
            for (JobInstance instance : jobRepository.getJobInstances(name, 0, MAX_HISTORY)) {
                for (JobExecution execution : jobRepository.getJobExecutions(instance)) {
                    if (matches(execution, status, from, to)) {
                        found.add(BatchJobSummary.from(execution));
                    }
                }
            }
        }
        return found.stream()
                .sorted(Comparator.comparing(BatchJobSummary::startTime,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(MAX_HISTORY)
                .toList();
    }

    /**
     * 중단 요청.
     *
     * <p><b>즉시 멈추지 않는다.</b> Spring Batch는 중단 플래그를 세우고, 실행 중인 Step이
     * 다음 커밋 지점에 도달했을 때 스스로 빠져나온다. 그래서 응답이 {@code STOPPING}이다.
     * 계산 한복판에서 스레드를 죽이면 절반만 저장된 회차가 남는다.
     *
     * @throws BusinessException 실행 정보 없음(ERR_BATCH_001), 중단 불가(ERR_BATCH_004)
     */
    public BatchJobDetail stop(long jobExecutionId) {
        JobExecution execution = load(jobExecutionId);
        if (!execution.isRunning()) {
            throw new BusinessException(ErrorCode.ERR_BATCH_004)
                    .with("jobExecutionId", jobExecutionId)
                    .with("status", execution.getStatus().name());
        }
        try {
            jobOperator.stop(execution);
            log.info("stop requested for job execution {}", jobExecutionId);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.ERR_BATCH_004)
                    .with("jobExecutionId", jobExecutionId)
                    .with("cause", e.getClass().getSimpleName());
        }
        return BatchJobDetail.from(load(jobExecutionId));
    }

    /**
     * 재시작.
     *
     * <p>같은 JobParameters로 새 {@code JobExecution}이 뜬다. MRP는 회차 ID가 파라미터에
     * 있으므로 <b>같은 회차로 돌아오며</b>, 계산 Step이 그 회차의 결과를 먼저 지운다.
     *
     * @throws BusinessException 실행 정보 없음(ERR_BATCH_001), 재시작 불가(ERR_BATCH_003)
     */
    public BatchJobDetail restart(long jobExecutionId) {
        JobExecution execution = load(jobExecutionId);
        if (execution.isRunning()) {
            // 도는 중인 실행을 재시작하면 같은 회차에 둘이 쓴다
            throw new BusinessException(ErrorCode.ERR_BATCH_003)
                    .with("jobExecutionId", jobExecutionId)
                    .with("status", execution.getStatus().name());
        }
        try {
            JobExecution restarted = jobOperator.restart(execution);
            log.info("restarted job execution {} as {}", jobExecutionId, restarted.getId());
            return BatchJobDetail.from(restarted);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.ERR_BATCH_003)
                    .with("jobExecutionId", jobExecutionId)
                    .with("cause", e.getClass().getSimpleName());
        }
    }

    private JobExecution load(long jobExecutionId) {
        JobExecution execution = jobRepository.getJobExecution(jobExecutionId);
        if (execution == null) {
            throw new BusinessException(ErrorCode.ERR_BATCH_001)
                    .with("jobExecutionId", jobExecutionId);
        }
        return execution;
    }

    private static boolean matches(JobExecution execution, String status,
                                   LocalDate from, LocalDate to) {
        if (status != null && !status.equalsIgnoreCase(execution.getStatus().name())) {
            return false;
        }
        LocalDateTime startTime = execution.getStartTime();
        if (startTime == null) {
            // 아직 시작하지 않은 실행. 기간 필터가 없을 때만 남긴다
            return from == null && to == null;
        }
        if (from != null && startTime.toLocalDate().isBefore(from)) {
            return false;
        }
        return to == null || !startTime.toLocalDate().isAfter(to);
    }

    /** Step별 통계까지 포함한 상세. */
    public record BatchJobDetail(
            Long jobExecutionId,
            String jobName,
            String status,
            String exitCode,
            LocalDateTime startTime,
            LocalDateTime endTime,
            Long durationMillis,
            long readCount,
            long writeCount,
            long skipCount,
            List<StepDetail> steps,
            List<String> failures) {

        static BatchJobDetail from(JobExecution execution) {
            List<StepDetail> steps = execution.getStepExecutions().stream()
                    .map(StepDetail::from)
                    .toList();

            return new BatchJobDetail(
                    execution.getId(),
                    execution.getJobInstance().getJobName(),
                    execution.getStatus().name(),
                    execution.getExitStatus().getExitCode(),
                    execution.getStartTime(),
                    execution.getEndTime(),
                    duration(execution),
                    steps.stream().mapToLong(StepDetail::readCount).sum(),
                    steps.stream().mapToLong(StepDetail::writeCount).sum(),
                    steps.stream().mapToLong(StepDetail::skipCount).sum(),
                    steps,
                    // 예외 전문이 아니라 메시지만 노출한다. 스택은 로그에만 남긴다
                    execution.getAllFailureExceptions().stream()
                            .map(Throwable::getMessage)
                            .toList());
        }
    }

    /** 목록용. Step 통계는 빼고 총계만 준다. */
    public record BatchJobSummary(
            Long jobExecutionId,
            String jobName,
            String status,
            LocalDateTime startTime,
            LocalDateTime endTime,
            Long durationMillis) {

        static BatchJobSummary from(JobExecution execution) {
            return new BatchJobSummary(
                    execution.getId(),
                    execution.getJobInstance().getJobName(),
                    execution.getStatus().name(),
                    execution.getStartTime(),
                    execution.getEndTime(),
                    duration(execution));
        }
    }

    /**
     * @param skipCount MRP에서는 <b>기준정보가 없어 계산하지 못한 품목 수</b>다.
     *                  프레임워크가 예외를 잡아 건너뛴 건수가 아니라 도메인이 센 값이다
     */
    public record StepDetail(
            String stepName,
            String status,
            long readCount,
            long writeCount,
            long skipCount,
            long commitCount,
            LocalDateTime startTime,
            LocalDateTime endTime) {

        static StepDetail from(StepExecution step) {
            return new StepDetail(
                    step.getStepName(),
                    step.getStatus().name(),
                    step.getReadCount(),
                    step.getWriteCount(),
                    step.getSkipCount(),
                    step.getCommitCount(),
                    step.getStartTime(),
                    step.getEndTime());
        }
    }

    private static Long duration(JobExecution execution) {
        if (execution.getStartTime() == null || execution.getEndTime() == null) {
            return null;
        }
        return java.time.Duration.between(execution.getStartTime(), execution.getEndTime())
                .toMillis();
    }
}
