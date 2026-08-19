package com.madp.common.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;
import java.util.Objects;

/**
 * 성공 응답에 실려 나가는 경고.
 *
 * <p>등록은 허용하되 알려야 하는 상황에 쓴다. 대표적으로 라인 CAPA 초과(ERR_PP_014) —
 * 8월에는 자동 평준화를 하지 않으므로 계획자가 판단하도록 정보만 준다.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Warning(String code, String message, Map<String, Object> detail) {

    public Warning {
        Objects.requireNonNull(code, "code must not be null");
        detail = detail == null ? null : Map.copyOf(detail);
    }

    public static Warning of(String code, String message) {
        return new Warning(code, message, null);
    }

    public static Warning of(String code, String message, Map<String, Object> detail) {
        return new Warning(code, message, detail);
    }
}
