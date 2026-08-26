package com.madp.domain.scm.domain.repository;

import com.madp.domain.scm.domain.entity.MrpPegging;

import java.util.List;

/**
 * Pegging 저장소.
 */
public interface MrpPeggingRepository {

    List<MrpPegging> saveAll(List<MrpPegging> links);

    /** 회차에 속한 Pegging 전부 삭제. 결과 행이 사라지면 근거도 함께 사라져야 한다. */
    int deleteByPlanId(Long mrpPlanId);

    /** 결과 행 하나의 직접 출처들. */
    List<MrpPegging> findByResultId(Long mrpResultId);

    /** 특정 생산계획이 만들어낸 소요 전부. "이 계획을 취소하면 무엇이 줄어드는가". */
    List<MrpPegging> findByProductionPlanId(Long productionPlanId);
}
