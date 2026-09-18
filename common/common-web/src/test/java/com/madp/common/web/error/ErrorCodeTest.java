package com.madp.common.web.error;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 422 상수는 Spring 7에서 deprecated다. 이유는 {@link ErrorCode} javadoc 참조. */
@SuppressWarnings("deprecation")
@DisplayName("ErrorCode — 에러 코드 체계")
class ErrorCodeTest {

    private static final Pattern CODE_FORMAT = Pattern.compile("ERR_[A-Z]+_\\d{3}");

    @Nested
    @DisplayName("체계 규칙")
    class Convention {

        @Test
        @DisplayName("모든 상수가 ERR_{도메인}_{번호} 형식이다")
        void namingConvention() {
            assertThat(ErrorCode.values())
                    .allSatisfy(code -> assertThat(CODE_FORMAT.matcher(code.name()).matches())
                            .as("%s", code.name())
                            .isTrue());
        }

        @Test
        @DisplayName("enum 상수명이 곧 코드 문자열이라 역변환이 된다")
        void nameIsCode() {
            assertThat(ErrorCode.ERR_SC_020.code()).isEqualTo("ERR_SC_020");
            assertThat(ErrorCode.from("ERR_SC_020")).isEqualTo(ErrorCode.ERR_SC_020);
        }

        @Test
        @DisplayName("정의되지 않은 코드는 변환에 실패한다")
        void unknownCode() {
            assertThatThrownBy(() -> ErrorCode.from("ERR_XX_999"))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("모든 코드에 메시지가 있다")
        void everyCodeHasMessage() {
            assertThat(ErrorCode.values())
                    .allSatisfy(code -> assertThat(code.defaultMessage()).isNotBlank());
        }

        @Test
        @DisplayName("900번대는 여기 없다 — MRP 예외 메시지는 HTTP 에러가 아니다")
        void noNineHundredBand() {
            assertThat(ErrorCode.values())
                    .noneMatch(code -> code.name().matches("ERR_\\w+_9\\d{2}"));
        }
    }

    @Nested
    @DisplayName("HTTP 상태 매핑")
    class StatusMapping {

        @Test
        @DisplayName("도메인 서비스가 쓰는 코드들이 문서대로 매핑된다")
        void domainCodes() {
            Map<ErrorCode, HttpStatus> expected = Map.of(
                    ErrorCode.ERR_SC_020, HttpStatus.UNPROCESSABLE_ENTITY,
                    ErrorCode.ERR_SC_021, HttpStatus.UNPROCESSABLE_ENTITY,
                    ErrorCode.ERR_SC_027, HttpStatus.UNPROCESSABLE_ENTITY,
                    ErrorCode.ERR_SC_041, HttpStatus.UNPROCESSABLE_ENTITY,
                    ErrorCode.ERR_SC_005, HttpStatus.UNPROCESSABLE_ENTITY,
                    ErrorCode.ERR_PP_006, HttpStatus.UNPROCESSABLE_ENTITY,
                    ErrorCode.ERR_PP_007, HttpStatus.UNPROCESSABLE_ENTITY,
                    ErrorCode.ERR_PP_014, HttpStatus.UNPROCESSABLE_ENTITY,
                    ErrorCode.ERR_PP_015, HttpStatus.UNPROCESSABLE_ENTITY);

            expected.forEach((code, status) ->
                    assertThat(code.httpStatus()).as("%s", code).isEqualTo(status));
        }

        @Test
        @DisplayName("404는 조회 실패에만 쓴다")
        void notFoundCodes() {
            assertThat(ErrorCode.ERR_SC_001.httpStatus()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(ErrorCode.ERR_DM_002.httpStatus()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(ErrorCode.ERR_PP_010.httpStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        }

        @Test
        @DisplayName("409는 중복 등록과 낙관적 락 충돌 두 종류다")
        void conflictHasTwoKinds() {
            assertThat(ErrorCode.ERR_SC_002.httpStatus()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(ErrorCode.ERR_PP_023.httpStatus()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(ErrorCode.ERR_SC_002).isNotEqualTo(ErrorCode.ERR_PP_023);
        }

        @Test
        @DisplayName("400은 형식 오류, 422는 비즈니스 규칙 위반")
        void badRequestVsUnprocessable() {
            assertThat(ErrorCode.ERR_SYS_001.httpStatus())
                    .as("Bean Validation 실패")
                    .isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(ErrorCode.ERR_SC_020.httpStatus())
                    .as("BOM 순환참조 — 형식은 맞지만 규칙 위반")
                    .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        }

        @Test
        @DisplayName("Content-Type 불일치는 서버 오류가 아니라 415다")
        void unsupportedMediaTypeIsClientError() {
            assertThat(ErrorCode.ERR_SYS_009.httpStatus())
                    .isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        }

        @Test
        @DisplayName("모든 상태가 4xx 또는 5xx다")
        void allAreErrors() {
            assertThat(ErrorCode.values())
                    .allSatisfy(code -> assertThat(code.httpStatus().isError())
                            .as("%s -> %s", code, code.httpStatus())
                            .isTrue());
        }
    }

    @Nested
    @DisplayName("대역 관리")
    class Bands {

        @Test
        @DisplayName("SC는 기준정보 001~ / BOM 020~ / 재고 040~ / MRP 060~ 으로 띄운다")
        void scBandsAreSeparated() {
            List<String> sc = Arrays.stream(ErrorCode.values())
                    .map(Enum::name)
                    .filter(n -> n.startsWith("ERR_SC_"))
                    .toList();

            assertThat(sc).contains("ERR_SC_006", "ERR_SC_020", "ERR_SC_040", "ERR_SC_060");
            assertThat(sc)
                    .as("대역 사이는 비워둔다")
                    .doesNotContain("ERR_SC_007", "ERR_SC_030", "ERR_SC_050");
        }

        @Test
        @DisplayName("8월 필수 도메인이 모두 정의되어 있다")
        void augustDomainsPresent() {
            for (String prefix : List.of("ERR_CM_", "ERR_DM_", "ERR_PP_", "ERR_SC_",
                    "ERR_BATCH_", "ERR_SYS_")) {
                assertThat(ErrorCode.values())
                        .as("%s", prefix)
                        .anyMatch(code -> code.name().startsWith(prefix));
            }
        }

        @Test
        @DisplayName("9월 도메인도 코드만 미리 확정해 둔다")
        void septemberDomainsReserved() {
            for (String prefix : List.of("ERR_AUTH_", "ERR_PU_", "ERR_LC_")) {
                assertThat(ErrorCode.values())
                        .as("%s", prefix)
                        .anyMatch(code -> code.name().startsWith(prefix));
            }
        }
    }
}
