package com.madp.domain.scm.domain.service.lotsizing;

import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.domain.scm.domain.vo.ItemSupplyPolicy;

import java.math.BigDecimal;

/**
 * Period Order Quantity — 9월 구현 예정.
 *
 * <p>기간 내 순소요량을 합산해 1회 발주하는 정책이라, 품목 단건이 아니라 <b>버킷 전체</b>를
 * 봐야 한다. 지금 인터페이스에는 단건 시그니처만 있으므로 계산할 수 없다. 8월에는
 * 자리만 잡아두고, 잘못 활성화되면 조용히 틀리는 대신 즉시 실패하게 한다.
 */
public final class PeriodOrderQtyStrategy implements LotSizingStrategy {

    @Override
    public BigDecimal calculate(BigDecimal netRequirement, ItemSupplyPolicy item) {
        throw new UnsupportedOperationException(
                "POQ is not implemented in the August scope; enable it in September");
    }

    @Override
    public LotSizingPolicy policy() {
        return LotSizingPolicy.POQ;
    }
}
