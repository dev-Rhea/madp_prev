package com.madp.domain.scm.domain.service;

import com.madp.domain.scm.domain.vo.MrpExceptionCode;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Lead Time Offsetting 결과.
 *
 * <p>날짜 하나만 돌려주면 "계산은 됐지만 이미 늦었다"와 "계산 자체가 불가능했다"를 구분할 수
 * 없다. MRP는 둘 다 결과로 기록해야 하므로 예외 코드를 함께 싣는다.
 *
 * @param orderReleaseDate 발주 착수일. skip된 경우 {@code null}
 * @param exceptions       기록할 MRP 예외 메시지
 */
public record LeadTimeOffsetResult(LocalDate orderReleaseDate, List<MrpExceptionCode> exceptions) {

    public LeadTimeOffsetResult {
        exceptions = List.copyOf(Objects.requireNonNull(exceptions, "exceptions must not be null"));
    }

    static LeadTimeOffsetResult resolved(LocalDate orderReleaseDate, List<MrpExceptionCode> exceptions) {
        return new LeadTimeOffsetResult(
                Objects.requireNonNull(orderReleaseDate, "orderReleaseDate must not be null"),
                exceptions);
    }

    static LeadTimeOffsetResult skipped(MrpExceptionCode reason) {
        return new LeadTimeOffsetResult(null, List.of(reason));
    }

    /** 계산이 불가능해 해당 품목을 건너뛰어야 하는지. */
    public boolean isSkipped() {
        return orderReleaseDate == null;
    }

    /** 발주 착수일이 이미 지났는지 (ERR_SC_901). 위험도 HIGH 판정의 근거가 된다. */
    public boolean isPastDue() {
        return exceptions.contains(MrpExceptionCode.ERR_SC_901);
    }

    /** ERROR 등급이 하나라도 있는지. 배치 상태를 COMPLETED_WITH_ERROR로 만든다. */
    public boolean hasError() {
        return exceptions.stream().anyMatch(MrpExceptionCode::isError);
    }

    /**
     * @throws IllegalStateException skip된 결과에서 날짜를 꺼내려는 경우
     */
    public LocalDate requireOrderReleaseDate() {
        if (isSkipped()) {
            throw new IllegalStateException("no order release date; item was skipped: " + exceptions);
        }
        return orderReleaseDate;
    }
}
