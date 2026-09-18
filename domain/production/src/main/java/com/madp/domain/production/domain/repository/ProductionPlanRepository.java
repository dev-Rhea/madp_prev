package com.madp.domain.production.domain.repository;

import com.madp.domain.production.domain.entity.ProductionPlan;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ProductionPlanRepository {

    ProductionPlan save(ProductionPlan plan);

    /** 저장하고 바로 flush한다. 버전을 실어 이벤트를 내보내려면 이걸 써야 한다. */
    ProductionPlan saveAndFlush(ProductionPlan plan);

    List<ProductionPlan> saveAll(List<ProductionPlan> plans);

    Optional<ProductionPlan> findById(Long id);

    void delete(ProductionPlan plan);

    /**
     * 같은 근거 수요계획으로 이미 생성된 계획.
     *
     * <p>월→일 분배를 두 번 실행했을 때 중복 생성을 막는다. 배치 재실행 멱등성과
     * 같은 성격의 문제다.
     */
    List<ProductionPlan> findByDemandPlanId(Long demandPlanId);

    /** 특정 라인·날짜의 계획 수량 합계. CAPA 검증에서 기존 계획까지 합산할 때 쓴다. */
    List<ProductionPlan> findByLineAndDate(Long lineId, LocalDate planDate);
}
