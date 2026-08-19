package com.madp.domain.scm.domain.vo;

/**
 * MRP 예외 메시지 (900번대). <b>HTTP 에러가 아니다.</b>
 *
 * <p>배치는 정상 완료되며, 계획 산출 결과로 기록되어 SC-31로 조회된다. 발주가 이미 늦었다는
 * 사실이나 기준정보가 비어 있다는 사실은 <b>계산 실패가 아니라 계산 결과</b>이므로, 예외를
 * 던져 배치를 세우는 대신 결과에 실어 보낸다.
 */
public enum MrpExceptionCode {

    /** 발주 착수일이 이미 지났습니다. 리드타임 부족 — 긴급 발주 또는 납기 조정. */
    ERR_SC_901(MrpSeverity.WARN, "발주 착수일이 이미 지났습니다"),

    /** 안전재고 미달 구간이 발생합니다. */
    ERR_SC_902(MrpSeverity.WARN, "안전재고 미달 구간이 발생합니다"),

    /** MOQ 적용으로 과잉 발주가 발생합니다. */
    ERR_SC_903(MrpSeverity.WARN, "MOQ 적용으로 과잉 발주가 발생합니다"),

    /** 리드타임 미설정 품목입니다. 기준정보 보완이 필요하며 해당 품목은 skip한다. */
    ERR_SC_904(MrpSeverity.ERROR, "리드타임 미설정 품목입니다"),

    /** BOM 유효기간 밖의 소요가 발생했습니다. */
    ERR_SC_905(MrpSeverity.ERROR, "BOM 유효기간 밖의 소요가 발생했습니다"),

    /** 순환 BOM으로 전개가 중단되었습니다. */
    ERR_SC_906(MrpSeverity.ERROR, "순환 BOM으로 전개가 중단되었습니다"),

    /** 공급업체가 지정되지 않은 원자재입니다. */
    ERR_SC_907(MrpSeverity.WARN, "공급업체가 지정되지 않은 원자재입니다");

    private final MrpSeverity severity;
    private final String message;

    MrpExceptionCode(MrpSeverity severity, String message) {
        this.severity = severity;
        this.message = message;
    }

    public MrpSeverity severity() {
        return severity;
    }

    public String message() {
        return message;
    }

    public boolean isError() {
        return severity == MrpSeverity.ERROR;
    }
}
