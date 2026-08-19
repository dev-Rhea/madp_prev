package com.madp.domain.scm.domain.service.lotsizing;

import com.madp.common.api.dto.LotSizingPolicy;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * 정책 → 전략 조회. 배치가 품목마다 전략을 고르므로 조회는 상수 시간이어야 한다.
 */
public final class LotSizingStrategies {

    private final Map<LotSizingPolicy, LotSizingStrategy> byPolicy;

    private LotSizingStrategies(Map<LotSizingPolicy, LotSizingStrategy> byPolicy) {
        this.byPolicy = byPolicy;
    }

    /** 8월 기본 구성 — L4L · FOQ 동작, POQ는 자리만. */
    public static LotSizingStrategies defaults() {
        return of(new LotForLotStrategy(), new FixedOrderQtyStrategy(), new PeriodOrderQtyStrategy());
    }

    public static LotSizingStrategies of(LotSizingStrategy... strategies) {
        Map<LotSizingPolicy, LotSizingStrategy> map = new EnumMap<>(LotSizingPolicy.class);
        for (LotSizingStrategy strategy : strategies) {
            Objects.requireNonNull(strategy, "strategy must not be null");
            LotSizingStrategy previous = map.put(strategy.policy(), strategy);
            if (previous != null) {
                throw new IllegalArgumentException("duplicate strategy for " + strategy.policy());
            }
        }
        return new LotSizingStrategies(map);
    }

    /**
     * @throws IllegalArgumentException 등록되지 않은 정책. 설정과 구성이 어긋난 상태다
     */
    public LotSizingStrategy get(LotSizingPolicy policy) {
        LotSizingStrategy strategy = byPolicy.get(policy);
        if (strategy == null) {
            throw new IllegalArgumentException("no lot sizing strategy registered for " + policy);
        }
        return strategy;
    }
}
