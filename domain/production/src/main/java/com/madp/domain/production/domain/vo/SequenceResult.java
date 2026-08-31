package com.madp.domain.production.domain.vo;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * 순서 결정 결과.
 *
 * <p><b>{@code setupChanges}와 {@code baselineSetupChanges}를 함께 담는다.</b> 줄어든
 * 횟수만 말하면 얼마나 줄었는지 알 수 없고, 기준선이 없으면 "줄였다"는 주장 자체에
 * 근거가 없다. 데모에서 설명할 숫자가 이 둘이다.
 *
 * @param baselineSetupChanges 그룹핑 없이 EDD만 적용했을 때의 전환 횟수
 * @param pulledForward        앞으로 당겨진 건수. 납기를 얼마나 양보했는지의 지표다
 */
public record SequenceResult(
        LocalDate targetDate,
        List<SequenceCandidate> ordered,
        int setupChanges,
        int baselineSetupChanges,
        int pulledForward) {

    public SequenceResult {
        Objects.requireNonNull(targetDate, "targetDate must not be null");
        ordered = List.copyOf(Objects.requireNonNull(ordered, "ordered must not be null"));
    }

    public static SequenceResult empty(LocalDate targetDate) {
        return new SequenceResult(targetDate, List.of(), 0, 0, 0);
    }

    public int size() {
        return ordered.size();
    }

    /** 줄인 전환 횟수. 음수가 나오면 그룹핑이 오히려 해가 됐다는 뜻이다. */
    public int setupChangesAvoided() {
        return baselineSetupChanges - setupChanges;
    }

    /**
     * 전환 감소율(%). 기준선이 0이면 <b>줄일 것이 애초에 없었다</b>는 뜻이라 0을 준다.
     */
    public int reductionPercent() {
        if (baselineSetupChanges == 0) {
            return 0;
        }
        return setupChangesAvoided() * 100 / baselineSetupChanges;
    }
}
