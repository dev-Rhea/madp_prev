package com.madp.domain.scm.batch;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;

/**
 * 같은 생산계획으로 MRP가 이미 돌고 있다. {@code ERR_SC_062} (409).
 *
 * <p><b>재시도 대상이 아니다.</b> 다시 걸어도 앞 실행이 끝날 때까지 같은 결과다.
 * 재시도 정책이 이 예외를 잡으면 락이 풀릴 때까지 무의미하게 반복한다.
 */
public class MrpAlreadyRunningException extends BusinessException {

    public MrpAlreadyRunningException(long productionPlanId) {
        super(ErrorCode.ERR_SC_062);
        with("productionPlanId", productionPlanId);
    }
}
