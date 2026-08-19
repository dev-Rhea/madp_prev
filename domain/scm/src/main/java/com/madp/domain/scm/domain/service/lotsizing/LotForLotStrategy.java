package com.madp.domain.scm.domain.service.lotsizing;

import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.domain.scm.domain.vo.ItemSupplyPolicy;

import java.math.BigDecimal;

/**
 * Lot for Lot — 순소요량을 그대로 발주한다. 잉여 재고를 남기지 않는다.
 */
public final class LotForLotStrategy implements LotSizingStrategy {

    @Override
    public BigDecimal calculate(BigDecimal netRequirement, ItemSupplyPolicy item) {
        return netRequirement;
    }

    @Override
    public LotSizingPolicy policy() {
        return LotSizingPolicy.L4L;
    }
}
