package com.madp.domain.production.domain.repository;

import com.madp.domain.production.domain.entity.ProductionOrder;
import com.madp.domain.production.domain.vo.ProductionOrderCursor;
import com.madp.domain.production.domain.vo.ProductionOrderSearchCondition;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 생산순서 저장소.
 */
public interface ProductionOrderRepository {

    /**
     * 순서 생성 결과를 한 번에 저장한다.
     *
     * <p>하루 480대 × 라인 수를 쓴다. 건별 저장은 성립하지 않는다.
     */
    List<ProductionOrder> saveAll(List<ProductionOrder> orders);

    ProductionOrder save(ProductionOrder order);

    Optional<ProductionOrder> findById(Long productionOrderId);

    /**
     * 목록. <b>커서 페이징이다.</b>
     *
     * <p>offset은 뒤로 갈수록 앞 행을 실제로 읽고 버린다. 생산순서는 라인 담당자가
     * 하루치를 처음부터 훑는 화면이라 순차 접근이 기본이고, 커서가 그 접근에 맞는다.
     *
     * @param cursor 이전 페이지의 마지막 위치. null이면 첫 페이지
     */
    List<ProductionOrder> search(ProductionOrderSearchCondition condition,
                                 ProductionOrderCursor cursor, int limit);

    long count(ProductionOrderSearchCondition condition);

    /** 라인·일자의 순서 전체. 재채번과 셋업 분석이 쓴다. */
    List<ProductionOrder> findByLineAndDate(Long lineId, LocalDate planDate);

    /**
     * 이 생산계획으로 이미 만들어진 오더가 있는가.
     *
     * <p>배치가 같은 계획을 두 번 펼치는 것을 막는다 — 순번만 다른 중복 오더가
     * 생기면 라인 담당자가 무엇을 만들어야 하는지 알 수 없다.
     */
    boolean existsByProductionPlanIds(List<Long> productionPlanIds);

    /** 라인·일자의 오더 삭제. 재생성 전에 부른다. */
    int deleteByLineAndDate(Long lineId, LocalDate planDate);
}
