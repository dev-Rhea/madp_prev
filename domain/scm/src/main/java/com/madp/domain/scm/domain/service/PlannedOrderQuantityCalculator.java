package com.madp.domain.scm.domain.service;

import com.madp.domain.scm.domain.service.lotsizing.LotSizingStrategies;
import com.madp.domain.scm.domain.service.lotsizing.LotSizingStrategy;
import com.madp.domain.scm.domain.vo.ItemSupplyPolicy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * 계획 발주 수량 확정 — 「날짜·수량 계산 규칙」 계산 순서 5~9단계.
 *
 * <pre>
 *   5. Lot Sizing  = 정책 적용 (L4L / FOQ)
 *   6. MOQ 적용    = max(결과, moq)
 *   7. 배수 반올림 = ceil(결과 / rounding_value) × rounding_value
 *   8. 정수 보정   = 단위가 EA 등이면 CEILING(0자리)
 *   9. 저장        = setScale(3, HALF_UP)
 * </pre>
 *
 * <p><b>순서가 규칙 그 자체다.</b> MOQ를 배수 반올림보다 <em>먼저</em> 적용해야 한다.
 * 뒤집으면 배수로 올린 값이 MOQ에 못 미쳐 다시 MOQ를 적용해야 하고, 그러면 이번엔 배수가
 * 깨진다. 이 클래스가 존재하는 이유는 그 순서를 한 곳에 가둬두기 위해서다 — 전략별로
 * 흩어놓으면 정책이 늘어날 때마다 순서가 어긋나기 시작한다.
 *
 * <p><b>올림만 쓴다.</b> 배수·정수 보정은 전부 CEILING이다. 자재는 남는 쪽보다 모자라는 쪽이
 * 항상 더 나쁘다. HALF_UP은 마지막 저장 단계에서 표시 정밀도를 맞출 때만 쓴다.
 */
public final class PlannedOrderQuantityCalculator {

    private final MrpQuantityPolicy policy;
    private final LotSizingStrategies strategies;

    public PlannedOrderQuantityCalculator() {
        this(MrpQuantityPolicy.defaults(), LotSizingStrategies.defaults());
    }

    public PlannedOrderQuantityCalculator(MrpQuantityPolicy policy, LotSizingStrategies strategies) {
        this.policy = Objects.requireNonNull(policy, "policy must not be null");
        this.strategies = Objects.requireNonNull(strategies, "strategies must not be null");
    }

    /**
     * @param netRequirement 순소요량 (0 이상)
     * @param item           품목 발주 속성
     * @return 저장 가능한 계획 발주 수량 (scale = {@code storageScale})
     */
    public BigDecimal plannedOrderQty(BigDecimal netRequirement, ItemSupplyPolicy item) {
        Objects.requireNonNull(netRequirement, "netRequirement must not be null");
        Objects.requireNonNull(item, "item must not be null");
        if (netRequirement.signum() < 0) {
            throw new IllegalArgumentException(
                    "netRequirement must not be negative: " + netRequirement);
        }
        if (netRequirement.signum() == 0) {
            return store(BigDecimal.ZERO);
        }

        LotSizingStrategy strategy = strategies.get(item.lotSizingPolicy());

        BigDecimal qty = strategy.calculate(netRequirement, item);   // 5
        qty = applyMinimumOrderQty(qty, item);                       // 6
        qty = applyRoundingValue(qty, item);                         // 7
        qty = applyDiscreteUnit(qty, item);                          // 8
        return store(qty);                                           // 9
    }

    /** 6. 최소 발주 수량. 미달이면 끌어올린다. */
    private BigDecimal applyMinimumOrderQty(BigDecimal qty, ItemSupplyPolicy item) {
        if (!item.hasMinimumOrderQty()) {
            return qty;
        }
        return qty.max(item.minimumOrderQty());
    }

    /** 7. 발주 배수. 항상 위쪽 배수로 올린다. */
    private BigDecimal applyRoundingValue(BigDecimal qty, ItemSupplyPolicy item) {
        if (!item.hasRoundingValue()) {
            return qty;
        }
        BigDecimal multiples = qty.divide(item.roundingValue(), 0, RoundingMode.CEILING);
        return multiples.multiply(item.roundingValue());
    }

    /** 8. 정수 단위 보정. 볼트 12.4개는 발주할 수 없다. */
    private BigDecimal applyDiscreteUnit(BigDecimal qty, ItemSupplyPolicy item) {
        if (!policy.isDiscrete(item.unit())) {
            return qty;
        }
        return qty.setScale(0, RoundingMode.CEILING);
    }

    /** 9. 저장 정밀도. 여기서만 HALF_UP을 쓴다. */
    private BigDecimal store(BigDecimal qty) {
        return qty.setScale(policy.storageScale(), policy.roundingMode());
    }

    public MrpQuantityPolicy policy() {
        return policy;
    }
}
