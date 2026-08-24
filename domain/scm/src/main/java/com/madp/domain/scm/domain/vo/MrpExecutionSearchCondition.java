package com.madp.domain.scm.domain.vo;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.domain.scm.domain.entity.MrpPlanStatus;

import java.time.LocalDate;

/**
 * MRP 실행 이력 조회 조건. {@code GET /mrp/executions}.
 *
 * <p>기간은 {@code started_at} 기준이다. 운영자가 찾는 것은 "언제 돌렸는가"다.
 */
public record MrpExecutionSearchCondition(
        LocalDate from,
        LocalDate to,
        MrpPlanStatus status) {

    public MrpExecutionSearchCondition {
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException(ErrorCode.ERR_SC_066)
                    .with("from", from.toString())
                    .with("to", to.toString());
        }
    }
}
