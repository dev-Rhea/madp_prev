package com.madp.domain.scm.domain.service;

import java.math.BigDecimal;

/**
 * 자재 수급 계산 중 발견한 기준정보·재고 오류.
 *
 * <p>도메인 서비스를 순수하게 유지하려고 common-web의 {@code BusinessException}을 쓰지 않는다.
 * 에러 코드 문자열만 들고 있다가 application 계층에서 변환한다.
 */
public class SupplyCalculationException extends RuntimeException {

    private final String errorCode;

    private SupplyCalculationException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    /** ERR_SC_023 — 소요량은 0보다 커야 합니다. */
    public static SupplyCalculationException invalidQtyPerUnit(BigDecimal qtyPerUnit) {
        return new SupplyCalculationException("ERR_SC_023",
                "qtyPerUnit must be positive: " + qtyPerUnit);
    }

    /** ERR_SC_024 — 스크랩률은 0 이상 1 미만이어야 합니다. */
    public static SupplyCalculationException invalidScrapRate(BigDecimal scrapRate) {
        return new SupplyCalculationException("ERR_SC_024",
                "scrapRate must be in [0, 1): " + scrapRate);
    }

    /** ERR_SC_041 — 재고가 음수가 될 수 없습니다. 데이터 오류이므로 배치를 중단한다. */
    public static SupplyCalculationException negativeOnHand(long itemId, BigDecimal onHand) {
        return new SupplyCalculationException("ERR_SC_041",
                "on-hand quantity must not be negative (item " + itemId + "): " + onHand);
    }

    /** ERR_SC_005 — Lot Sizing 정책에 필요한 값이 누락되었습니다. */
    public static SupplyCalculationException missingLotSizingParameter(
            long itemId, String parameter) {
        return new SupplyCalculationException("ERR_SC_005",
                "missing lot sizing parameter '" + parameter + "' for item " + itemId);
    }

    public String errorCode() {
        return errorCode;
    }
}
