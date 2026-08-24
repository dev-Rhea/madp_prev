package com.madp.domain.scm.domain.vo;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;

import java.time.LocalDate;

/**
 * MRP 결과 목록 조회 조건. API 명세서 4.3의 {@code GET /mrp/results} 쿼리.
 *
 * <p>기간은 <b>소요일</b> 기준이다. 발주일 기준이 아니다 — 계획자가 먼저 보는 것은
 * "언제 필요한가"이고, "언제 발주해야 하는가"는 그 행 안에 있다.
 *
 * @param itemType  FERT / HALB / ROH. null이면 전체
 * @param riskLevel 위험도 필터. 명세서에는 없지만 같은 인덱스로 처리되고,
 *                  위험도 화면이 이 목록을 재사용한다
 */
public record MrpResultSearchCondition(
        Long mrpPlanId,
        String itemType,
        LocalDate from,
        LocalDate to,
        RiskLevel riskLevel,
        OrderType orderType) {

    public MrpResultSearchCondition {
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException(ErrorCode.ERR_SC_066)
                    .with("from", from.toString())
                    .with("to", to.toString());
        }
    }

    public static MrpResultSearchCondition ofPlan(Long mrpPlanId) {
        return new MrpResultSearchCondition(mrpPlanId, null, null, null, null, null);
    }
}
