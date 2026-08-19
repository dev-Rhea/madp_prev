package com.madp.domain.master.domain.service;

/**
 * BOM 구조 규칙 위반의 최상위 예외.
 *
 * <p>도메인 서비스는 순수하게 유지하므로 여기서 {@code BusinessException}(common-web)을
 * 던지지 않는다. 에러 코드 문자열만 들고 있다가 application 계층에서
 * {@code ErrorCode.valueOf(errorCode)}로 변환한다. enum 상수명이 곧 에러 코드 문자열이라
 * 이 역변환이 성립한다.
 */
public abstract class BomStructureException extends RuntimeException {

    private final String errorCode;

    protected BomStructureException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    /** 예: {@code "ERR_SC_020"}. */
    public String errorCode() {
        return errorCode;
    }
}
