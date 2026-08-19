package com.madp.common.web.error;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 비즈니스 규칙 위반. {@link ErrorCode}를 담아 던지면 {@code GlobalExceptionHandler}가
 * 일관된 포맷으로 변환한다.
 *
 * <p><b>도메인 서비스는 이 예외를 쓰지 않는다.</b> 순수 도메인 서비스(BomCycleValidator,
 * WorkingDayCalculator 등)는 common-web에 의존하지 않으려고 자기 패키지의 예외에 코드
 * 문자열만 담는다. application 계층이 그것을 잡아 이 예외로 옮긴다.
 */
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;
    private final String field;
    private final Map<String, Object> detail;

    public BusinessException(ErrorCode errorCode) {
        this(errorCode, errorCode.defaultMessage(), null, null);
    }

    public BusinessException(ErrorCode errorCode, String message) {
        this(errorCode, message, null, null);
    }

    public BusinessException(ErrorCode errorCode, Map<String, Object> detail) {
        this(errorCode, errorCode.defaultMessage(), null, detail);
    }

    public BusinessException(ErrorCode errorCode, String message, String field,
                             Map<String, Object> detail) {
        super(message == null ? errorCode.defaultMessage() : message);
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
        this.field = field;
        this.detail = detail == null ? null : Map.copyOf(detail);
    }

    /** 상세 정보 한 건을 얹은 사본. */
    public BusinessException with(String key, Object value) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (detail != null) {
            merged.putAll(detail);
        }
        merged.put(key, value);
        return new BusinessException(errorCode, getMessage(), field, merged);
    }

    public BusinessException onField(String field) {
        return new BusinessException(errorCode, getMessage(), field, detail);
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public String field() {
        return field;
    }

    public Map<String, Object> detail() {
        return detail;
    }
}
