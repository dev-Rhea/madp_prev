package com.madp.domain.scm.domain.vo;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;

import java.time.LocalDate;

/**
 * 위험도 목록 조회 조건. API 명세서 4.4의 {@code GET /supply-risks}.
 *
 * @param mrpPlanId 대상 회차. null이면 <b>가장 최근에 끝난 회차</b>를 본다.
 *                  계획자가 평소 보는 것은 최신 결과이고, 회차 지정은 비교할 때만 쓴다
 * @param riskLevel 위험도 필터. <b>조회 시점 기준으로 재판정한 값</b>과 비교된다
 * @param from      소요일 하한
 */
public record SupplyRiskSearchCondition(
        Long mrpPlanId,
        Long itemId,
        String itemType,
        RiskLevel riskLevel,
        LocalDate from,
        LocalDate to) {

    public SupplyRiskSearchCondition {
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException(ErrorCode.ERR_SC_066)
                    .with("from", from.toString())
                    .with("to", to.toString());
        }
    }

    /** 회차 고정. 캐시 키가 되므로 확정된 값이어야 한다. */
    public SupplyRiskSearchCondition pinnedTo(Long resolvedMrpPlanId) {
        return new SupplyRiskSearchCondition(
                resolvedMrpPlanId, itemId, itemType, riskLevel, from, to);
    }
}
