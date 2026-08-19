package com.madp.common.web.response;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("응답 봉투")
class ApiResponseTest {

    @Nested
    @DisplayName("ApiResponse")
    class Envelope {

        @Test
        @DisplayName("성공 응답")
        void success() {
            ApiResponse<String> response = ApiResponse.ok("payload");

            assertThat(response.success()).isTrue();
            assertThat(response.data()).isEqualTo("payload");
            assertThat(response.error()).isNull();
            assertThat(response.timestamp()).isNotNull();
        }

        @Test
        @DisplayName("본문 없는 성공 — 삭제·확정처럼 돌려줄 것이 없는 경우")
        void successWithoutBody() {
            ApiResponse<Void> response = ApiResponse.ok();

            assertThat(response.success()).isTrue();
            assertThat(response.data()).isNull();
        }

        @Test
        @DisplayName("에러 응답")
        void error() {
            ErrorBody body = ErrorBody.of("ERR_SC_020", "BOM 순환 참조가 발생합니다",
                    Map.of("cyclePath", List.of(1001L, 2001L, 3001L, 1001L)));

            ApiResponse<Void> response = ApiResponse.error(body);

            assertThat(response.success()).isFalse();
            assertThat(response.data()).isNull();
            assertThat(response.error().code()).isEqualTo("ERR_SC_020");
            assertThat(response.error().detail()).containsKey("cyclePath");
        }

        @Test
        @DisplayName("경고를 동반한 성공 — CAPA 초과 등록 허용")
        void successWithWarnings() {
            List<Warning> warnings = List.of(Warning.of("ERR_PP_014", "라인 생산능력을 초과합니다",
                    Map.of("capacity", 500, "planned", 620)));

            ApiResponse<String> response = ApiResponse.ok("planId-1", warnings);

            assertThat(response.success()).isTrue();
            assertThat(response.hasWarnings()).isTrue();
            assertThat(response.warnings().get(0).code()).isEqualTo("ERR_PP_014");
        }

        @Test
        @DisplayName("경고가 비어 있으면 null로 접어 응답에서 빠진다")
        void emptyWarningsBecomeNull() {
            ApiResponse<String> response = ApiResponse.ok("x", List.of());

            assertThat(response.warnings()).isNull();
            assertThat(response.hasWarnings()).isFalse();
        }

        @Test
        @DisplayName("에러 본문 없이 error()를 호출할 수 없다")
        void errorRequiresBody() {
            assertThatThrownBy(() -> ApiResponse.error(null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    @Nested
    @DisplayName("ErrorBody")
    class Error {

        @Test
        @DisplayName("detail은 불변 사본으로 보관한다")
        void detailIsCopied() {
            java.util.Map<String, Object> mutable = new java.util.HashMap<>();
            mutable.put("k", "v");
            ErrorBody body = ErrorBody.of("ERR_SYS_001", "msg", mutable);

            mutable.put("k2", "v2");

            assertThat(body.detail()).hasSize(1);
            assertThatThrownBy(() -> body.detail().put("x", "y"))
                    .isInstanceOf(UnsupportedOperationException.class);
        }

        @Test
        @DisplayName("field와 detail을 덧붙일 수 있다")
        void withers() {
            ErrorBody body = ErrorBody.of("ERR_SYS_001", "msg")
                    .withField("components")
                    .withDetail(Map.of("k", "v"));

            assertThat(body.field()).isEqualTo("components");
            assertThat(body.detail()).containsEntry("k", "v");
        }
    }

    @Nested
    @DisplayName("BusinessException")
    class Business {

        @Test
        @DisplayName("코드만 주면 기본 메시지를 쓴다")
        void defaultMessage() {
            BusinessException e = new BusinessException(ErrorCode.ERR_SC_020);

            assertThat(e.getMessage()).isEqualTo(ErrorCode.ERR_SC_020.defaultMessage());
            assertThat(e.errorCode()).isEqualTo(ErrorCode.ERR_SC_020);
        }

        @Test
        @DisplayName("상세 정보를 얹은 사본을 만든다")
        void withDetail() {
            BusinessException e = new BusinessException(ErrorCode.ERR_PP_023)
                    .with("yourVersion", 3)
                    .with("currentVersion", 5)
                    .onField("version");

            assertThat(e.detail()).containsEntry("yourVersion", 3)
                    .containsEntry("currentVersion", 5);
            assertThat(e.field()).isEqualTo("version");
            assertThat(e.errorCode()).isEqualTo(ErrorCode.ERR_PP_023);
        }

        @Test
        @DisplayName("도메인 서비스의 문자열 코드를 enum으로 옮길 수 있다")
        void fromDomainStringCode() {
            // BomCycleValidator가 던진 예외의 errorCode() 문자열을 받았다고 가정
            String fromDomain = "ERR_SC_020";

            BusinessException e = new BusinessException(ErrorCode.from(fromDomain));

            assertThat(e.errorCode()).isEqualTo(ErrorCode.ERR_SC_020);
        }
    }

    @Nested
    @DisplayName("PageResponse")
    class Paging {

        @Test
        @DisplayName("총 페이지 수를 올림으로 계산한다")
        void totalPages() {
            assertThat(PageResponse.of(List.of("a"), 0, 10, 95).totalPages()).isEqualTo(10);
            assertThat(PageResponse.of(List.of("a"), 0, 10, 100).totalPages()).isEqualTo(10);
            assertThat(PageResponse.of(List.of("a"), 0, 10, 101).totalPages()).isEqualTo(11);
            assertThat(PageResponse.of(List.of(), 0, 10, 0).totalPages()).isZero();
        }

        @Test
        @DisplayName("다음 페이지 존재 여부")
        void hasNext() {
            assertThat(PageResponse.of(List.of("a"), 0, 10, 95).hasNext()).isTrue();
            assertThat(PageResponse.of(List.of("a"), 9, 10, 95).hasNext()).isFalse();
        }

        @Test
        @DisplayName("내용을 변환해도 페이징 정보는 유지된다")
        void map() {
            PageResponse<Integer> mapped =
                    PageResponse.of(List.of("a", "bb"), 1, 10, 42).map(String::length);

            assertThat(mapped.content()).containsExactly(1, 2);
            assertThat(mapped.page()).isEqualTo(1);
            assertThat(mapped.totalElements()).isEqualTo(42);
        }

        @Test
        @DisplayName("size가 0 이하면 거부한다")
        void rejectsInvalidSize() {
            assertThatThrownBy(() -> PageResponse.of(List.of(), 0, 0, 10))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("CursorResponse")
    class Cursor {

        @Test
        @DisplayName("다음 커서가 있으면 hasNext")
        void hasNext() {
            assertThat(CursorResponse.of(List.of("a"), "eyJpZCI6MTB9").hasNext()).isTrue();
            assertThat(CursorResponse.last(List.of("a")).hasNext()).isFalse();
        }

        @Test
        @DisplayName("size는 실제 반환 건수다")
        void sizeIsContentSize() {
            assertThat(CursorResponse.of(List.of("a", "b", "c"), "next").size()).isEqualTo(3);
        }

        @Test
        @DisplayName("변환해도 커서는 유지된다")
        void map() {
            CursorResponse<Integer> mapped =
                    CursorResponse.of(List.of("a", "bb"), "next").map(String::length);

            assertThat(mapped.content()).containsExactly(1, 2);
            assertThat(mapped.nextCursor()).isEqualTo("next");
        }
    }
}
