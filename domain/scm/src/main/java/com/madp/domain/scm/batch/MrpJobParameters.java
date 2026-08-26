package com.madp.domain.scm.batch;

import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;

import java.time.LocalDate;

/**
 * {@code mrpCalculateJob}의 파라미터.
 *
 * <p><b>{@code mrpPlanId}가 식별 파라미터에 포함된다.</b> Spring Batch는 식별 파라미터가
 * 같으면 같은 JobInstance로 보고, 완료된 JobInstance는 다시 실행하지 못하게 막는다.
 * 회차 ID를 넣으면 회차 하나가 JobInstance 하나에 대응하므로:
 *
 * <ul>
 *   <li>재시작하면 <b>같은 회차</b>로 돌아온다 — 결과를 지우고 다시 쓰면 그만이다</li>
 *   <li>다시 돌리고 싶으면 새 회차를 만든다. 과거 회차는 그대로 남는다</li>
 * </ul>
 *
 * <p>{@code RunIdIncrementer}를 쓰지 않은 이유가 이것이다. 실행할 때마다 {@code run.id}를
 * 올리면 JobInstance가 매번 새로 생겨 <b>재시작이라는 개념 자체가 사라진다.</b> 중단된
 * 실행을 이어받는 것이 이 배치의 요구사항이므로 맞지 않는다.
 */
public final class MrpJobParameters {

    public static final String JOB_NAME = "mrpCalculateJob";

    public static final String MRP_PLAN_ID = "mrpPlanId";
    public static final String PRODUCTION_PLAN_ID = "productionPlanId";
    public static final String TARGET_FROM = "targetFrom";
    public static final String TARGET_TO = "targetTo";

    /** Step 사이로 넘기는 값. ExecutionContext 키다. */
    public static final String CTX_RESULT_COUNT = "mrp.resultCount";
    public static final String CTX_EXCEPTION_COUNT = "mrp.exceptionCount";
    public static final String CTX_SKIPPED_COUNT = "mrp.skippedCount";
    public static final String CTX_LLC_RECALCULATED = "mrp.llcRecalculated";

    private MrpJobParameters() {
    }

    public static JobParameters of(long mrpPlanId, long productionPlanId,
                                   LocalDate targetFrom, LocalDate targetTo) {
        return new JobParametersBuilder()
                .addLong(MRP_PLAN_ID, mrpPlanId)
                .addLong(PRODUCTION_PLAN_ID, productionPlanId)
                .addString(TARGET_FROM, targetFrom.toString())
                .addString(TARGET_TO, targetTo.toString())
                .toJobParameters();
    }

    public static long mrpPlanId(JobParameters parameters) {
        return required(parameters.getLong(MRP_PLAN_ID), MRP_PLAN_ID);
    }

    public static long productionPlanId(JobParameters parameters) {
        return required(parameters.getLong(PRODUCTION_PLAN_ID), PRODUCTION_PLAN_ID);
    }

    public static LocalDate targetFrom(JobParameters parameters) {
        return LocalDate.parse(required(parameters.getString(TARGET_FROM), TARGET_FROM));
    }

    public static LocalDate targetTo(JobParameters parameters) {
        return LocalDate.parse(required(parameters.getString(TARGET_TO), TARGET_TO));
    }

    /**
     * 파라미터가 없으면 <b>즉시 끊는다.</b> null인 채로 계산에 들어가면 엉뚱한 회차를
     * 덮어쓰거나 NPE가 계산 한복판에서 터진다.
     */
    private static <T> T required(T value, String name) {
        if (value == null) {
            throw new IllegalArgumentException("missing job parameter: " + name);
        }
        return value;
    }
}
