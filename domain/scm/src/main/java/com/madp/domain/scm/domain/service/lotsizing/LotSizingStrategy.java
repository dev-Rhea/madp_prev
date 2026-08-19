package com.madp.domain.scm.domain.service.lotsizing;

import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.domain.scm.domain.vo.ItemSupplyPolicy;

import java.math.BigDecimal;

/**
 * 순소요량을 계획 발주 수량으로 바꾸는 정책.
 *
 * <p>여기서는 <b>정책 고유의 계산만</b> 한다. MOQ · 배수 반올림 · 정수 보정은
 * 모든 정책에 공통이므로 {@code PlannedOrderQuantityCalculator}가 이후 단계에서 적용한다.
 * 정책마다 공통 보정을 재구현하면 순서가 어긋나기 시작한다.
 */
public interface LotSizingStrategy {

    /**
     * @param netRequirement 순소요량 (scale 6, 0 이상)
     * @param item           품목 발주 속성
     * @return 정책을 적용한 발주 수량. 아직 공통 보정 전이다
     */
    BigDecimal calculate(BigDecimal netRequirement, ItemSupplyPolicy item);

    LotSizingPolicy policy();
}
