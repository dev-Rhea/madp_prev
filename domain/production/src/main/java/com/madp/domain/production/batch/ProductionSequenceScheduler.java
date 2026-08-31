package com.madp.domain.production.batch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * 생산순서 생성 스케줄. <b>매일 02:00.</b>
 *
 * <h2>왜 02:00인가</h2>
 * 야간 조업이 끝나고 주간 조업이 시작되기 전이다. 이 시간에 만들어야 아침에 라인
 * 담당자가 그날 순서를 열어볼 수 있고, MRP 배치와도 시간대가 겹치지 않는다.
 *
 * <h2>대상 날짜는 "내일"이다</h2>
 * 새벽 2시에 오늘 순서를 만들면 이미 늦다 — 담당자는 전날 퇴근 전에 내일 순서를
 * 확인하고 싶어 한다. 오늘 것을 다시 만드는 것은 수동 실행 API가 맡는다.
 *
 * <h2>기본적으로 꺼져 있다</h2>
 * 로컬과 테스트에서 새벽 2시에 배치가 도는 것은 사고다. 운영 프로파일에서만 켠다.
 */
@Component
@ConditionalOnProperty(name = "madp.production.sequence.schedule.enabled",
        havingValue = "true")
public class ProductionSequenceScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(ProductionSequenceScheduler.class);

    private final JobOperator jobOperator;
    private final Job productionSequenceGenerateJob;
    private final Clock clock;
    private final List<Long> plantIds;

    public ProductionSequenceScheduler(
            JobOperator jobOperator,
            Job productionSequenceGenerateJob,
            Clock clock,
            @Value("${madp.production.sequence.schedule.plant-ids:1}") List<Long> plantIds) {

        this.jobOperator = jobOperator;
        this.productionSequenceGenerateJob = productionSequenceGenerateJob;
        this.clock = clock;
        this.plantIds = List.copyOf(plantIds);
    }

    /**
     * 공장마다 따로 돌린다.
     *
     * <p>한 공장이 실패해도 <b>나머지는 계속 돈다.</b> 하나로 묶으면 A공장의 기준정보
     * 결손 때문에 B공장 라인이 순서 없이 아침을 맞는다.
     */
    @Scheduled(cron = "${madp.production.sequence.schedule.cron:0 0 2 * * *}")
    public void generateTomorrow() {
        LocalDate target = LocalDate.now(clock).plusDays(1);

        for (Long plantId : plantIds) {
            try {
                long executionId = jobOperator.start(productionSequenceGenerateJob,
                        ProductionSequenceJobParameters.of(plantId, target)).getId();

                log.info("scheduled sequence generation started: plant={}, date={}, exec={}",
                        plantId, target, executionId);
            } catch (Exception e) {
                // 여기서 던지면 남은 공장이 돌지 않는다. 실패는 배치 이력에 남으므로
                // 상태 조회 API로 확인할 수 있다
                log.error("sequence generation failed for plant {} on {}: {}",
                        plantId, target, e.toString());
            }
        }
    }
}
