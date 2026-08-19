package com.madp.domain.scm.domain.service;

import java.math.RoundingMode;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * 수량 계산의 정밀도 규칙. {@code madp.scm.mrp} 설정과 1:1로 대응한다.
 *
 * <p>로직에 상수를 박지 않고 이 객체로 빼두면, 규칙이 바뀔 때 고칠 곳이 한 군데로 모인다.
 * 순수 값 객체이므로 {@code @ConfigurationProperties} 레코드가 이걸 만들어 넘기면 된다.
 *
 * @param calculationScale 중간 계산 scale. 이 정밀도를 유지한 채 마지막에 한 번만 반올림한다
 * @param storageScale     저장 scale. {@code NUMERIC(15,3)}에 맞춘다
 * @param roundingMode     저장 시 반올림 방향
 * @param discreteUnits    정수 단위. 이 단위는 항상 CEILING으로 올린다
 */
public record MrpQuantityPolicy(
        int calculationScale,
        int storageScale,
        RoundingMode roundingMode,
        Set<String> discreteUnits) {

    public MrpQuantityPolicy {
        if (calculationScale < 0) {
            throw new IllegalArgumentException("calculationScale must not be negative");
        }
        if (storageScale < 0 || storageScale > calculationScale) {
            throw new IllegalArgumentException(
                    "storageScale must be between 0 and calculationScale: " + storageScale);
        }
        Objects.requireNonNull(roundingMode, "roundingMode must not be null");
        Objects.requireNonNull(discreteUnits, "discreteUnits must not be null");
        discreteUnits = discreteUnits.stream()
                .map(u -> u.toUpperCase(Locale.ROOT))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /** 설정 문서의 기본값 — scale 6 / 3, HALF_UP, EA·SET·BOX·PCS. */
    public static MrpQuantityPolicy defaults() {
        return new MrpQuantityPolicy(6, 3, RoundingMode.HALF_UP,
                Set.of("EA", "SET", "BOX", "PCS"));
    }

    /**
     * 정수로만 발주할 수 있는 단위인지.
     *
     * <p>볼트 12.4개를 발주할 수는 없다. 단위가 없으면(null) 연속 단위로 본다.
     */
    public boolean isDiscrete(String unit) {
        return unit != null && discreteUnits.contains(unit.toUpperCase(Locale.ROOT));
    }
}
