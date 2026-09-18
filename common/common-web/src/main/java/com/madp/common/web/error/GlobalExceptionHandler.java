package com.madp.common.web.error;

import com.madp.common.web.response.ApiResponse;
import com.madp.common.web.response.ErrorBody;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 모든 예외를 {@link ApiResponse} 포맷으로 변환한다.
 *
 * <p>모듈마다 예외 처리를 따로 구현하면 응답 포맷이 갈라진다. 변환 지점을 여기 하나로 묶는다.
 *
 * <p><b>내부 정보를 응답에 담지 않는다.</b> 스택 트레이스·SQL·테이블명은 로그로만 나간다.
 * 예상치 못한 예외는 전부 ERR_SYS_002로 뭉뚱그리고, 원인은 traceId로 로그에서 찾는다.
 *
 * <p><b>로그 레벨을 등급으로 나눈다.</b> 4xx 비즈니스 예외는 정상 흐름의 일부라 WARN,
 * 5xx만 ERROR로 남긴다. 사용자가 잘못 입력할 때마다 ERROR가 쌓이면 진짜 장애가 묻힌다.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusiness(BusinessException e) {
        ErrorCode code = e.errorCode();
        logByStatus(code.httpStatus(), e, "business exception: {}", code.code());

        ErrorBody body = new ErrorBody(code.code(), e.getMessage(), e.field(), e.detail());
        return ResponseEntity.status(code.httpStatus()).body(ApiResponse.error(body));
    }

    /** Bean Validation 실패 — 형식 오류이므로 400. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException e) {
        Map<String, Object> fieldErrors = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors().forEach(error ->
                fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage()));

        String firstField = fieldErrors.keySet().stream().findFirst().orElse(null);
        log.warn("validation failed: {}", fieldErrors);

        return build(ErrorCode.ERR_SYS_001, firstField, Map.of("fields", fieldErrors));
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiResponse<Void>> handleMalformedRequest(Exception e) {
        log.warn("malformed request: {}", e.getMessage());
        return build(ErrorCode.ERR_SYS_001, null, null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotFound(NoResourceFoundException e) {
        log.warn("no resource: {}", e.getResourcePath());
        return build(ErrorCode.ERR_SYS_007, null, null);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(
            HttpRequestMethodNotSupportedException e) {
        log.warn("method not supported: {}", e.getMethod());
        return build(ErrorCode.ERR_SYS_008, null, null);
    }

    /**
     * {@code Content-Type} 누락·불일치 — 415.
     *
     * <p>이게 없으면 마지막 그물에 걸려 500이 된다. 헤더를 빠뜨린 curl 한 줄이 서버 장애로
     * 기록되고 ERROR 로그가 쌓인다. 데모 리허설에서 {@code -H}를 뺀 요청으로 드러났다.
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaTypeNotSupported(
            HttpMediaTypeNotSupportedException e) {
        log.warn("media type not supported: {}", e.getContentType());
        return build(ErrorCode.ERR_SYS_009, null, null);
    }

    /**
     * 다른 서비스에 닿지 못함 — 503.
     *
     * <p>master가 별도 프로세스로 떨어진 뒤(MSA ④) 생긴 실패다. 연결 거부·타임아웃·상대의 5xx는
     * 이 서비스의 결함이 아니라 의존 대상이 일시적으로 없는 것이다. 500으로 두면 ERROR 로그가
     * 쌓이고 호출자는 다시 시도해도 되는지 알 수 없다. 503은 잠시 뒤 다시 하라는 뜻이 분명하다.
     */
    @ExceptionHandler({ResourceAccessException.class, HttpServerErrorException.class})
    public ResponseEntity<ApiResponse<Void>> handleUpstreamUnavailable(Exception e) {
        log.warn("upstream service unavailable: {}", e.getMessage());
        return build(ErrorCode.ERR_SYS_003, null, null);
    }

    /**
     * 마지막 그물. 여기까지 온 예외는 우리가 예상하지 못한 것이므로 상세를 노출하지 않는다.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception e) {
        log.error("unhandled exception", e);
        return build(ErrorCode.ERR_SYS_002, null, null);
    }

    private ResponseEntity<ApiResponse<Void>> build(
            ErrorCode code, String field, Map<String, Object> detail) {

        ErrorBody body = new ErrorBody(code.code(), code.defaultMessage(), field, detail);
        return ResponseEntity.status(code.httpStatus()).body(ApiResponse.error(body));
    }

    private void logByStatus(HttpStatus status, Exception e, String format, Object arg) {
        if (status.is5xxServerError()) {
            log.error(format, arg, e);
        } else {
            log.warn(format + " - {}", arg, e.getMessage());
        }
    }
}
