package com.madp.domain.production.batch;

import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;

import java.time.LocalDate;

/**
 * {@code productionSequenceGenerateJob}의 파라미터.
 *
 * <p>{@code (plantId, planDate)}가 식별 파라미터다. <b>하루치가 JobInstance 하나</b>에
 * 대응하므로 재시작이 같은 날짜로 돌아오고, 재실행하면 그 라인·일자를 지우고 다시 만든다.
 */
public final class ProductionSequenceJobParameters {

    public static final String PLANT_ID = "plantId";
    public static final String PLAN_DATE = "planDate";

    public static final String CTX_SETUP_CHANGES_AVOIDED = "sequence.setupChangesAvoided";

    private ProductionSequenceJobParameters() {
    }

    public static JobParameters of(long plantId, LocalDate planDate) {
        return new JobParametersBuilder()
                .addLong(PLANT_ID, plantId)
                .addString(PLAN_DATE, planDate.toString())
                .toJobParameters();
    }

    public static long plantId(JobParameters parameters) {
        Long value = parameters.getLong(PLANT_ID);
        if (value == null) {
            throw new IllegalArgumentException("missing job parameter: " + PLANT_ID);
        }
        return value;
    }

    public static LocalDate planDate(JobParameters parameters) {
        String value = parameters.getString(PLAN_DATE);
        if (value == null) {
            throw new IllegalArgumentException("missing job parameter: " + PLAN_DATE);
        }
        return LocalDate.parse(value);
    }
}
