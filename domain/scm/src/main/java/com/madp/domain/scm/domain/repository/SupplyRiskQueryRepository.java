package com.madp.domain.scm.domain.repository;

import com.madp.domain.scm.domain.vo.SupplyRisk;
import com.madp.domain.scm.domain.vo.SupplyRiskSearchCondition;

import java.time.LocalDate;
import java.util.List;

/**
 * 위험도 조회 저장소. {@code mrp_result}에서 파생하며 자체 테이블은 없다.
 *
 * <p><b>{@code today}를 인자로 받는다.</b> 구현이 {@code LocalDate.now()}를 직접 부르면
 * "발주일이 지났는가"라는 판정을 테스트할 방법이 없어진다. 이 값이 곧 판정 기준이므로
 * 호출자가 정한다.
 */
public interface SupplyRiskQueryRepository {

    /**
     * 위험 줄 목록. 급한 것부터 정렬된다.
     *
     * <p>오프셋 페이징인 이유는 명세서 4.4가 {@code page/size}로 규정했기 때문이다.
     * 위험도 화면은 앞쪽 몇 페이지만 보는 작업 목록이라 뒤 페이지 비용이 문제되지 않는다.
     * MRP 결과 목록과 성격이 다르다.
     */
    List<SupplyRisk> search(SupplyRiskSearchCondition condition, LocalDate today,
                            long offset, int limit);

    long count(SupplyRiskSearchCondition condition, LocalDate today);

    /** 품목 하나의 구간 전체. 요약으로 접기 전의 원본이다. */
    List<SupplyRisk> findByItem(Long mrpPlanId, Long itemId,
                                LocalDate from, LocalDate to, LocalDate today);
}
