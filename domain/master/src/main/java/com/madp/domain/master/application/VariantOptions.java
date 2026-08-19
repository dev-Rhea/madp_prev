package com.madp.domain.master.application;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * 사양 옵션 목록 ↔ {@code option_json} 문자열 변환.
 *
 * <p><b>손으로 JSON을 만들지 않는다.</b> 옵션 값에 따옴표나 역슬래시가 들어오면
 * 문자열 조합은 곧바로 깨진 JSON을 만든다. 그렇게 저장된 값은 나중에 파싱할 때
 * 터지는데, 그때는 원인이 등록 시점이라는 걸 알기 어렵다.
 *
 * <p><b>Jackson 3을 쓴다.</b> Spring Boot 4는 {@code tools.jackson}(Jackson 3) 기반의
 * {@code JsonMapper}를 등록하며, 그것이 {@link ObjectMapper}를 상속하므로 이 타입으로
 * 주입받으면 애플리케이션 전역 설정을 그대로 공유한다. Jackson 2의
 * {@code com.fasterxml.jackson.databind.ObjectMapper}는 Boot 4에 자동설정이 없어
 * 주입을 요구하면 기동이 실패한다.
 *
 * <p>Jackson 3에서 {@link JacksonException}은 {@code RuntimeException}이다. Jackson 2의
 * {@code JsonProcessingException}(checked)과 달리 컴파일러가 처리를 강제하지 않으므로,
 * <b>잡아야 할 곳을 의식적으로 정해야 한다.</b> 아래 두 메서드가 그 판단이다.
 */
@Component
public class VariantOptions {

    private static final TypeReference<List<String>> LIST_OF_STRING = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public VariantOptions(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 저장용 직렬화.
     *
     * <p>실패하면 400으로 돌려준다. 등록 요청이 처리되지 않았다는 사실을 호출자가 알아야 한다.
     *
     * @return 옵션이 없으면 null — 컬럼을 비워둔다
     * @throws BusinessException 직렬화 실패
     */
    public String serialize(List<String> options) {
        if (options == null || options.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(options);
        } catch (JacksonException e) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, "invalid options")
                    .onField("options");
        }
    }

    /**
     * 조회용 역직렬화.
     *
     * <p>파싱 실패나 null이면 <b>예외 대신 빈 목록</b>을 준다. 과거에 잘못 저장된 데이터
     * 한 건 때문에 목록 조회 전체가 500이 되면 안 된다.
     */
    public List<String> deserialize(String optionJson) {
        if (optionJson == null || optionJson.isBlank()) {
            return List.of();
        }
        try {
            List<String> parsed = objectMapper.readValue(optionJson, LIST_OF_STRING);
            return parsed == null ? List.of() : List.copyOf(parsed);
        } catch (JacksonException e) {
            return List.of();
        }
    }
}
