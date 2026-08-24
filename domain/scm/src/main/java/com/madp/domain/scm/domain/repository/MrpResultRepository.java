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

    long countByPlanId(Long mrpPlanId);
}
