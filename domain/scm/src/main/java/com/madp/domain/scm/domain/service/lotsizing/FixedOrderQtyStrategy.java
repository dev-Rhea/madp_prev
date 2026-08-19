package com.madp.domain.scm.domain.service.lotsizing;

import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.domain.scm.domain.service.SupplyCalculationException;
import com.madp.domain.scm.domain.vo.ItemSupplyPolicy;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Fixed Order Quantity — 고정 로트 단위로 올려서 발주한다.
 *
 * <pre>
 *   plannedOrderQty = ceil(netRequirement / lotSize) x lotSize
 *   예: netReq 1200, lotSize 500 -> ceil(2.4) = 3 -> 1500
 * </pre>
 *
 * <p>나눗셈 결과를 <b>CEILING</b>으로 정수화한다. HALF_UP으로 하면 1200/500=2.4가 2가 되어
 * 1000만 발주하게 되고, 소요를 채우지 못한다. 자재는 모자라는 쪽이 항상 더 나쁘다.
 */
public final class FixedOrderQtyStrategy implements LotSizingStrategy {

    @Override
    public BigDecimal calculate(BigDecimal netRequirement, ItemSupplyPolicy item) {
        BigDecimal lotSize = item.lotSize();
        if (lotSize == null || lotSize.signum() <= 0) {
            throw SupplyCalculationException.missingLotSizingParameter(item.itemId(), "lotSize");
        }
        if (netRequirement.signum() == 0) {
            return netRequirement;
        }
        BigDecimal lots = netRequirement.divide(lotSize, 0, RoundingMode.CEILING);
        return lots.multiply(lotSize);
    }

    @Override
    public LotSizingPolicy policy() {
        return LotSizingPolicy.FOQ;
    }
}
