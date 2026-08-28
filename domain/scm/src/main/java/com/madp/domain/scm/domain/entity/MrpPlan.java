package com.madp.domain.scm.domain.entity;

import com.madp.common.jpa.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;

/**
 * MRP 한 회차 — {@code mrp_result}·{@code mrp_pegging}·{@code mrp_exception}을 묶는 헤더.
 *
 * <p><b>회차 개념이 없으면 결과를 비교할 수 없다.</b> MRP는 하루에도 여러 번 돌아가고,
 * 계획자가 실제로 하는 일은 "어제 계획과 무엇이 달라졌는가"를 보는 것이다. 결과 행을
 * 덮어쓰면 그 질문이 성립하지 않는다.
 *
 * <p>{@code jobExecutionId}는 9월 Spring Batch 전환 대비다. 지금은 null이고,
 * 배치로 감쌀 때 {@code StepExecution}에서 채운다.
 */
@Entity
@Table(
        name = "mrp_plan",
        schema = "scm_db",
        indexes = {
                @Index(name = "idx_mrp_plan_source", columnList = "production_plan_id"),
                @Index(name = "idx_mrp_plan_status", columnList = "status, started_at"),
                /*
                 * findLatestFinished()용. RUNNING·FAILED를 부등호로 걸러 최신 하나를
                 * 집으므로 status 선두 인덱스로는 탐색이 되지 않는다 — 정렬만 인덱스로
                 * 해결하고 상위 몇 건에서 상태를 확인하는 편이 빠르다.
                 */
                @Index(name = "idx_mrp_plan_started", columnList = "started_at")
        })
public class MrpPlan extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "mrp_plan_id")
    private Long id;

    /** 실행을 촉발한 생산계획. 스키마 간 FK는 걸지 않는다. */
    @Column(name = "production_plan_id", nullable = false)
    private Long productionPlanId;

    @Column(name = "target_from", nullable = false)
    private LocalDate targetFrom;

    @Column(name = "target_to", nullable = false)
    private LocalDate targetTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private MrpPlanStatus status;

    @Column(name = "job_execution_id")
    private Long jobExecutionId;

    @Column(name = "exception_count", nullable = false)
    private int exceptionCount;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    protected MrpPlan() {
    }

    private MrpPlan(Long productionPlanId, LocalDate targetFrom, LocalDate targetTo,
                    Instant startedAt) {
        this.productionPlanId = productionPlanId;
        this.targetFrom = targetFrom;
        this.targetTo = targetTo;
        this.status = MrpPlanStatus.RUNNING;
        this.exceptionCount = 0;
        this.startedAt = startedAt;
    }

    /**
     * 실행 시작. <b>계산 전에 저장한다.</b>
     *
     * <p>결과 행이 {@code mrp_plan_id}를 필요로 하기도 하고, 도중에 죽었을 때
     * RUNNING으로 남은 행이 있어야 무엇이 실패했는지 알 수 있다.
     */
    public static MrpPlan start(Long productionPlanId, LocalDate targetFrom, LocalDate targetTo,
                                Instant startedAt) {
        if (productionPlanId == null) {
            throw new IllegalArgumentException("productionPlanId must not be null");
        }
        if (targetFrom == null || targetTo == null) {
            throw new IllegalArgumentException("target period must not be null");
        }
        if (targetFrom.isAfter(targetTo)) {
            throw new IllegalArgumentException(
                    "targetFrom must not be after targetTo: " + targetFrom + " ~ " + targetTo);
        }
        return new MrpPlan(productionPlanId, targetFrom, targetTo, startedAt);
    }

    /**
     * 완료 처리. ERROR 예외가 있으면 {@code COMPLETED_WITH_ERROR}가 된다.
     *
     * @param exceptionCount 기록된 예외 건수 (WARN 포함)
     * @param hasError       ERROR 등급이 하나라도 있는가
     */
    public void complete(int exceptionCount, boolean hasError, Instant finishedAt) {
        requireRunning();
        this.exceptionCount = exceptionCount;
        this.status = hasError ? MrpPlanStatus.COMPLETED_WITH_ERROR : MrpPlanStatus.COMPLETED;
        this.finishedAt = finishedAt;
    }

    /** 계산이 중단됐다. 결과 행은 신뢰할 수 없다. */
    public void fail(Instant finishedAt) {
        requireRunning();
        this.status = MrpPlanStatus.FAILED;
        this.finishedAt = finishedAt;
    }

    /**
     * 재시작. 종료 상태를 되돌려 RUNNING으로 만든다.
     *
     * <p><b>새 회차를 만들지 않는 이유.</b> 재시작은 같은 JobInstance의 이어달리기이고,
     * 회차를 새로 파면 실패한 껍데기가 이력에 쌓여 "몇 번 돌렸나"를 셀 수 없게 된다.
     * 결과 행은 호출자가 미리 지운다.
     */
    public void reopen(Instant restartedAt) {
        this.status = MrpPlanStatus.RUNNING;
        this.exceptionCount = 0;
        this.startedAt = restartedAt;
        this.finishedAt = null;
    }

    /** 9월 Spring Batch 전환 시 StepExecution 연결. */
    public void linkJobExecution(Long jobExecutionId) {
        this.jobExecutionId = jobExecutionId;
    }

    private void requireRunning() {
        if (status.isFinished()) {
            throw new IllegalStateException("mrp plan already finished: " + status);
        }
    }

    public Long getId() {
        return id;
    }

    public Long getProductionPlanId() {
        return productionPlanId;
    }

    public LocalDate getTargetFrom() {
        return targetFrom;
    }

    public LocalDate getTargetTo() {
        return targetTo;
    }

    public MrpPlanStatus getStatus() {
        return status;
    }

    public Long getJobExecutionId() {
        return jobExecutionId;
    }

    public int getExceptionCount() {
        return exceptionCount;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }
}
