package com.madp.domain.scm.domain.service;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Objects;

/**
 * 총소요량 산출 — 「날짜·수량 계산 규칙」 계산 순서 1·2단계.
 *
 * <pre>
 *   1. 총소요량    = Σ(상위 계획수량 × qty_per_unit)     [scale 6]
 *   2. 스크랩 반영 = 총소요량 × (1 + scrap_rate)         [scale 6]
 * </pre>
 *
 * <p><b>여기서는 반올림하지 않는다.</b> 정수화는 계획 발주 수량을 확정하는 마지막 단계의
 * 몫이다. 레벨마다 정수로 반올림하면 5레벨 BOM의 최하위 자재에서 오차가 눈에 띄게 벌어진다.
 * 중간값은 {@code calculationScale}(기본 6)로만 맞춘다 — 곱셈이 누적되며 scale이 무한정
 * 자라는 것을 막기 위한 것이고, 소수점 6자리에서의 절삭은 최종 CEILING에 묻힌다.
 */
public final class GrossRequirementCalculator {

    private static final BigDecimal ONE = BigDecimal.ONE;

    private final MrpQuantityPolicy policy;

    public GrossRequirementCalculator() {
        this(MrpQuantityPolicy.defaults());
    }

    public GrossRequirementCalculator(MrpQuantityPolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy must not be null");
    }

    /**
     * 상위 품목 계획수량 하나가 만들어내는 하위 자재 소요량. 스크랩까지 반영한다.
     *
     * @param parentPlannedQty 상위 품목의 계획 수량
     * @param qtyPerUnit       단위당 소요량. 0 이하면 ERR_SC_023
     * @param scrapRate        스크랩률. null이면 0으로 본다. [0, 1) 밖이면 ERR_SC_024
     */
    public BigDecimal componentRequirement(
            BigDecimal parentPlannedQty, BigDecimal qtyPerUnit, BigDecimal scrapRate) {

        Objects.requireNonNull(parentPlannedQty, "parentPlannedQty must not be null");
        Objects.requireNonNull(qtyPerUnit, "qtyPerUnit must not be null");
        if (qtyPerUnit.signum() <= 0) {
            throw SupplyCalculationException.invalidQtyPerUnit(qtyPerUnit);
        }
        return applyScrap(parentPlannedQty.multiply(qtyPerUnit), scrapRate);
    }

    /**
     * 스크랩 반영. <b>가산 방식</b>이다.
     *
     * <pre>
     *   ⭕ 총소요 × (1 + scrap_rate)   불량분만큼 더 투입
     *   ❌ 총소요 × (1 - scrap_rate)   방향이 반대
     * </pre>
     *
     * <p>엄밀하게는 {@code 총소요 / (1 - scrap_rate)}가 불량률 개념에 맞지만, 실무에서는
     * 가산 방식이 일반적이라 8월은 여기에 통일한다 (ADR 대상).
     */
    public BigDecimal applyScrap(BigDecimal grossRequirement, BigDecimal scrapRate) {
        Objects.requireNonNull(grossRequirement, "grossRequirement must not be null");
        if (scrapRate == null || scrapRate.signum() == 0) {
            return scaled(grossRequirement);
        }
        if (scrapRate.signum() < 0 || scrapRate.compareTo(ONE) >= 0) {
            throw SupplyCalculationException.invalidScrapRate(scrapRate);
        }
        return scaled(grossRequirement.multiply(ONE.add(scrapRate)));
    }

    /**
     * 같은 자재에 걸린 여러 상위 품목의 소요를 합산한다.
     *
     * <p>동일 자재가 여러 레벨·여러 부모에 등장하므로, LLC가 가리키는 레벨에 도달했을 때
     * 이 합계가 그 자재의 총소요량이 된다.
     */
    public BigDecimal accumulate(Collection<BigDecimal> requirements) {
        Objects.requireNonNull(requirements, "requirements must not be null");
        BigDecimal total = BigDecimal.ZERO;
        for (BigDecimal requirement : requirements) {
            total = total.add(Objects.requireNonNull(requirement, "requirement must not be null"));
        }
        return scaled(total);
    }

    private BigDecimal scaled(BigDecimal value) {
        return value.setScale(policy.calculationScale(), policy.roundingMode());
    }

    public MrpQuantityPolicy policy() {
        return policy;
    }
}
