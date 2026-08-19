package com.madp.common.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;
import java.util.Objects;

/**
 * 에러 응답 본문.
 *
 * <p><b>내부 정보를 담지 않는다.</b> 스택 트레이스·SQL·테이블명은 로그에만 남긴다.
 * {@code detail}에는 클라이언트가 실제로 쓸 수 있는 값만 넣는다 (예: 순환 경로, 충돌 버전).
 *
 * @param code    {@code ERR_SC_020} 형태
 * @param message 사용자에게 보여줄 메시지
 * @param field   문제가 된 요청 필드. 없으면 null
 * @param detail  추가 정보. 없으면 null
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorBody(String code, String message, String field, Map<String, Object> detail) {

    public ErrorBody {
        Objects.requireNonNull(code, "code must not be null");
        Objects.requireNonNull(message, "message must not be null");
        detail = detail == null ? null : Map.copyOf(detail);
    }

    public static ErrorBody of(String code, String message) {
        return new ErrorBody(code, message, null, null);
    }

    public static ErrorBody of(String code, String message, Map<String, Object> detail) {
        return new ErrorBody(code, message, null, detail);
    }

    public ErrorBody withField(String field) {
        return new ErrorBody(code, message, field, detail);
    }

    public ErrorBody withDetail(Map<String, Object> detail) {
        return new ErrorBody(code, message, field, detail);
    }
}
