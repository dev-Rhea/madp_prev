package com.madp.domain.scm.domain.repository;

import com.madp.domain.scm.domain.entity.MrpResult;

import java.util.List;

/**
 * MRP 결과 저장소.
 */
public interface MrpResultRepository {

    /**
     * 회차 결과를 한 번에 저장한다.
     *
     * <p>행 수가 품목 수 × 소요일 수만큼 나오므로 건별 저장은 성립하지 않는다.
     *
     * @return 저장된 엔티티. <b>PK가 채워져 있어야 한다</b> — Pegging이 이 ID를 가리킨다
     */
    List<MrpResult> saveAll(List<MrpResult> results);

    List<MrpResult> findByPlanId(Long mrpPlanId);

    /**
     * 회차의 결과 행을 전부 지운다. <b>재시작 멱등성의 핵심이다.</b>
     *
     * <p>중단된 실행이 남긴 절반짜리 결과 위에 다시 쓰면 같은 소요가 두 번 잡힌다.
     *
     * @return 지운 행 수
     */
    int deleteByPlanId(Long mrpPlanId);

    long countByPlanId(Long mrpPlanId);
}
