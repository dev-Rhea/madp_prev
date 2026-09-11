package com.madp.domain.scm.domain.service;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * 순소요량 산출 — 「날짜·수량 계산 규칙」 계산 순서 3·4단계.
 *
 * <pre>
 *   3. 순소요량  = 스크랩반영 총소요 − 가용재고 − 입고예정 + 안전재고   [scale 6]
 *   4. 음수 절단 = max(순소요량, 0)
 * </pre>
 *
 * <p><b>안전재고는 더한다.</b> 소요를 채우고 나서도 안전재고만큼은 남아 있어야 하므로,
 * 그만큼 추가로 조달해야 한다. 빼는 방향으로 잘못 쓰면 재고가 항상 안전재고 아래로 깔린다.
 *
 * <p><b>순소요량 0은 결과 행을 만들지 않는다.</b> 자재 대부분은 재고로 충당되므로, 0인 행까지
 * 저장하면 {@code mrp_result}가 품목 수 × 기간만큼 부풀어 조회가 느려진다.
 * {@link #createsResultRow(BigDecimal)}로 판정한다.
 */
public final class NetRequirementCalculator {

    private final MrpQuantityPolicy policy;

    public NetRequirementCalculator() {
        this(MrpQuantityPolicy.defaults());
    }

    public NetRequirementCalculator(MrpQuantityPolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy must not be null");
    }

    /**
     * @param itemId              품목 ID. 오류 메시지 추적용
     * @param grossRequirement    스크랩까지 반영된 총소요량
     * @param onHand              이 버킷 시작 시점의 가용재고. 품목의 첫 버킷이면 현재고이고,
     *                            이후는 앞 버킷에서 넘어온 값이다. null이면 0.
     *                            <b>음수면 ERR_SC_041로 배치를 중단한다</b>
     * @param scheduledReceipts   이 버킷 구간에 도착하는 입고예정. null이면 0
     * @param safetyStock         안전재고. null이면 0
     * @return 순소요량 (0 이상, scale 6)
     */
    public BigDecimal netRequirement(
            long itemId,
            BigDecimal grossRequirement,
            BigDecimal onHand,
            BigDecimal scheduledReceipts,
            BigDecimal safetyStock) {

        Objects.requireNonNull(grossRequirement, "grossRequirement must not be null");

        BigDecimal stock = orZero(onHand);
        if (stock.signum() < 0) {
            // 재고가 음수라는 건 계산으로 메울 수 있는 상황이 아니다. 데이터를 고쳐야 한다.
            throw SupplyCalculationException.negativeOnHand(itemId, stock);
        }

        BigDecimal net = grossRequirement
                .subtract(stock)
                .subtract(orZero(scheduledReceipts))
                .add(orZero(safetyStock));

        if (net.signum() < 0) {
            net = BigDecimal.ZERO;   // 재고 과잉. 발주 불필요
        }
        return net.setScale(policy.calculationScale(), policy.roundingMode());
    }

    /**
     * 이 순소요량으로 {@code mrp_result} 행을 만들어야 하는지.
     *
     * <p>{@code madp.scm.mrp.skip-zero-net-requirement}에 대응한다.
     */
    public boolean createsResultRow(BigDecimal netRequirement) {
        return netRequirement != null && netRequirement.signum() > 0;
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    public MrpQuantityPolicy policy() {
        return policy;
    }
}
