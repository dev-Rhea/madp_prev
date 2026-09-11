package com.madp.domain.scm.application;

import com.madp.common.event.ProductionPlanConfirmedEvent;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.domain.scm.application.MrpJobLauncher.MrpRunAccepted;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDate;

/**
 * 생산계획 확정 → MRP 실행.
 *
 * <h2>{@code AFTER_COMMIT}이어야 하는 이유</h2>
 * 기본 페이즈로 두면 생산계획 저장 트랜잭션 안에서 리스너가 돈다. 저장이 롤백돼도
 * MRP는 이미 돌기 시작한 상태가 되고, <b>수십만 건을 계산한 뒤 근거가 사라진다.</b>
 *
 * <h2>대상 기간은 그 달 전체다</h2>
 * 이벤트는 하루치 계획 하나를 알려주지만 그 하루만 계산하는 것은 의미가 없다.
 * 리드타임이 며칠에서 몇 주라 인접한 날의 소요가 같은 발주로 묶이고, 하루씩 끊어
 * 돌리면 같은 자재가 날짜별로 쪼개져 발주된다.
 *
 * <p>{@code MrpOrchestrator}는 어차피 구간 안의 확정 계획을 <b>전부</b> 모아 계산하므로,
 * 한 달을 잡으면 그 달에 확정된 것이 한 번에 반영된다.
 *
 * <h2>확정을 30번 하면 MRP가 30번 도는가</h2>
 * 아니다. 분산 락이 그것을 막는다.
 *
 * <p>월→일 분배로 만든 30건을 차례로 확정하면 첫 번째가 MRP를 띄우고, 나머지 29건은
 * 락에 막혀 {@code ERR_SC_062}로 튕긴다. <b>그 튕김은 오류가 아니라 합치기다</b> —
 * 이미 도는 회차가 같은 구간의 확정 계획을 전부 읽으므로 중복 실행이 무의미하다.
 * 그래서 이 예외만 삼킨다.
 *
 * <p><b>남는 빈틈은 있다.</b> 계산이 확정 목록을 읽은 뒤에 확정된 건은 그 회차에
 * 들어가지 않는다. 배치가 본질적으로 갖는 시점 문제이고, 계획자가 수동으로 다시
 * 돌리거나 야간 배치가 덮는다. 이 창을 없애려면 확정을 큐에 모아 디바운스해야 하는데,
 * 그 복잡도를 8월 범위에서 감당할 이유가 없다.
 *
 * <h2>{@code NOT_SUPPORTED}여야 하는 이유</h2>
 * 커밋 이후라도 원래 트랜잭션의 자원은 아직 묶여 있다. 그대로 부르면
 * {@code MrpJobLauncher}의 회차 저장이 <b>이미 끝난 트랜잭션에 합류하고</b>, IDENTITY
 * insert가 flush까지 미뤄져 회차 ID가 null로 남는다. 실제로 이렇게 됐다:
 *
 * <pre>
 * NullPointerException: Cannot invoke "java.lang.Long.longValue()" because the return
 *   value of "com.madp.domain.scm.domain.entity.MrpPlan.getId()" is null
 * </pre>
 *
 * <p>아래에서 {@code RuntimeException}을 삼키므로 확정은 성공으로 응답하고 MRP만
 * 조용히 안 돈다 — 데모 1:30의 "확정하는 순간 MRP는 이미 한 번 돌았습니다"가 거짓이 된다.
 *
 * <p>{@code REQUIRES_NEW}로도 안 된다. 그러면 새 트랜잭션 안에서 {@code jobOperator.start()}가
 * 불리고, Spring Batch는 기존 트랜잭션 안의 Job 생성을 거부한다. 필요한 것은 새
 * 트랜잭션이 아니라 <b>트랜잭션이 없는 상태</b>다.
 *
 * <h2>MRP가 못 떠도 확정은 성공한다</h2>
 * 확정과 MRP는 별개 사건이다. 여기서 예외를 올려도 이미 커밋된 확정은 되돌아가지
 * 않고, 호출자에게는 정체 모를 실패로만 보인다. 전부 잡아 로그로 남긴다.
 */
@Component
@ConditionalOnProperty(name = "madp.scm.mrp.auto-trigger.enabled",
        havingValue = "true", matchIfMissing = true)
public class ProductionPlanConfirmedListener {

    private static final Logger log =
            LoggerFactory.getLogger(ProductionPlanConfirmedListener.class);

    private final MrpJobLauncher jobLauncher;

    public ProductionPlanConfirmedListener(MrpJobLauncher jobLauncher) {
        this.jobLauncher = jobLauncher;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(ProductionPlanConfirmedEvent event) {
        LocalDate from = event.planDate().withDayOfMonth(1);
        LocalDate to = from.plusMonths(1).minusDays(1);

        try {
            MrpRunAccepted accepted =
                    jobLauncher.launch(event.productionPlanId(), from, to);

            log.info("mrp triggered by plan confirmation: planId={}, period={}~{}, "
                            + "mrpPlanId={}, jobExecutionId={}",
                    event.productionPlanId(), from, to,
                    accepted.mrpPlanId(), accepted.jobExecutionId());

        } catch (BusinessException e) {
            if (e.errorCode() == ErrorCode.ERR_SC_062) {
                // 합치기다. 이미 도는 회차가 같은 구간을 계산한다
                log.info("mrp already running for plan {} — skipping duplicate trigger",
                        event.productionPlanId());
                return;
            }
            log.warn("mrp trigger failed for plan {} ({}): {}",
                    event.productionPlanId(), e.errorCode(), e.getMessage());

        } catch (RuntimeException e) {
            // 확정 자체는 이미 커밋됐다. 여기서 터뜨려도 되돌릴 것이 없고
            // 호출자에게는 정체 모를 실패로만 보인다
            log.error("mrp trigger failed unexpectedly for plan {}",
                    event.productionPlanId(), e);
        }
    }
}
