package com.madp.domain.production.application;

import com.madp.common.event.DemandPlanConfirmedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 수요계획 확정 구독자.
 *
 * <p><b>{@code AFTER_COMMIT}이 핵심이다.</b> 기본 페이즈로 두면 수요계획 저장 트랜잭션
 * 안에서 리스너가 돌고, 저장이 롤백돼도 후속 처리는 이미 일어난 상태가 된다.
 *
 * <p>이 배선이 <b>9월 전환의 연습</b>이기도 하다. Kafka로 옮길 때 발행 지점은 Outbox,
 * 구독 지점은 Consumer가 되지만 경계는 그대로다. 처음부터 커밋 이후로 끊어두면
 * 그때 트랜잭션 구조를 다시 짤 일이 없다.
 *
 * <p><b>8월에는 로깅만 한다.</b> 수요 확정이 곧바로 생산계획을 만들지는 않는다 —
 * 월→일 분배는 계획자가 {@code POST /production-plans/explode}로 명시적으로 실행한다.
 * 자동 생성하면 수요 하나 확정할 때마다 계획이 바뀌어 계획자가 통제할 수 없다.
 */
@Component
public class DemandPlanConfirmedListener {

    private static final Logger log = LoggerFactory.getLogger(DemandPlanConfirmedListener.class);

    /**
     * @param event 확정된 수요계획
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(DemandPlanConfirmedEvent event) {
        // TODO(mps-auto): 자동 분배가 필요해지면 여기서 PlanExplosionService를 호출한다.
        //  지금은 계획자가 explode를 명시적으로 실행하는 흐름이다.
        log.info("demand plan confirmed: id={}, item={}, yearMonth={}, qty={}",
                event.demandPlanId(), event.itemId(), event.yearMonth(), event.targetQty());
    }
}
