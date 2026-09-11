package com.madp.domain.scm.domain.repository;

import com.madp.domain.scm.domain.entity.MrpPlan;

import java.util.List;
import java.util.Optional;

/**
 * MRP 회차 저장소.
 */
public interface MrpPlanRepository {

    MrpPlan save(MrpPlan plan);

    /**
     * 회차에 Job 실행 ID를 붙인다. <b>그 컬럼 하나만 바꾼다.</b>
     *
     * <p>{@code plan.linkJobExecution(id)} 후 {@link #save}로 하면 안 된다. Job은
     * 비동기로 이미 돌기 시작했고, 작은 계획이면 접수 스레드가 여기 오기 전에 회차를
     * {@code COMPLETED}로 끝낸다. 그 뒤에 접수 스레드가 들고 있던 {@code RUNNING}
     * 엔티티를 저장하면 <b>끝난 회차가 조용히 RUNNING으로 되돌아간다</b> — {@code MrpPlan}에는
     * {@code @Version}이 없어 막을 장치가 없다.
     */
    void linkJobExecution(Long mrpPlanId, Long jobExecutionId);

    Optional<MrpPlan> findById(Long mrpPlanId);

    /** 특정 생산계획에 대해 실행된 회차들. 최신순 — 회차 비교의 출발점이다. */
    List<MrpPlan> findByProductionPlanId(Long productionPlanId);

    /** 가장 최근 회차. 조회 API가 회차를 지정하지 않았을 때의 기본값이다. */
    Optional<MrpPlan> findLatest(Long productionPlanId);

    /**
     * 가장 최근에 <b>끝난</b> 회차.
     *
     * <p>위험도 화면이 회차를 지정하지 않았을 때 본다. RUNNING을 집으면 절반만 저장된
     * 결과를 보여주게 되므로 제외한다. { COMPLETED_WITH_ERROR}는 포함한다 —
     * 일부 품목이 skip됐을 뿐 나머지 판정은 유효하다.
     */
    Optional<MrpPlan> findLatestFinished();
}
