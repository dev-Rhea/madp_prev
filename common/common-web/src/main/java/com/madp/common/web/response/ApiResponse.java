package com.madp.common.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 모든 API의 응답 봉투.
 *
 * <pre>
 * {
 *   "success": false,
 *   "data": null,
 *   "error": { "code": "ERR_SC_020", "message": "...", "detail": {...} },
 *   "timestamp": "2026-08-12T10:00:00Z"
 * }
 * </pre>
 *
 * <p><b>모듈마다 응답 포맷을 따로 만들면 갈라진다.</b> 성공이든 실패든 이 봉투 하나로
 * 통일하고, 변환은 {@code GlobalExceptionHandler}가 전담한다.
 *
 * <p>{@code timestamp}는 감사 시각이므로 {@link Instant}(UTC)다. 계획 날짜와 달리
 * 시각 개념이 맞는 자리다.
 *
 * @param <T>       응답 본문 타입
 * @param success   성공 여부
 * @param data      본문. 실패거나 본문이 없으면 null
 * @param error     에러. 성공이면 null
 * @param warnings  경고. 없으면 null (등록은 됐지만 알려야 하는 경우)
 * @param timestamp 응답 생성 시각 (UTC)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(
        boolean success,
        T data,
        ErrorBody error,
        List<Warning> warnings,
        Instant timestamp) {

    public ApiResponse {
        warnings = (warnings == null || warnings.isEmpty()) ? null : List.copyOf(warnings);
        timestamp = timestamp == null ? Instant.now() : timestamp;
    }

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, null, null, Instant.now());
    }

    /** 본문 없는 성공 — 삭제·확정처럼 돌려줄 것이 없는 경우. */
    public static ApiResponse<Void> ok() {
        return new ApiResponse<>(true, null, null, null, Instant.now());
    }

    /** 경고를 동반한 성공 — 등록은 됐지만 CAPA를 넘겼다든지. */
    public static <T> ApiResponse<T> ok(T data, List<Warning> warnings) {
        return new ApiResponse<>(true, data, null, warnings, Instant.now());
    }

    public static <T> ApiResponse<T> error(ErrorBody error) {
        Objects.requireNonNull(error, "error must not be null");
        return new ApiResponse<>(false, null, error, null, Instant.now());
    }

    public boolean hasWarnings() {
        return warnings != null && !warnings.isEmpty();
    }
}
