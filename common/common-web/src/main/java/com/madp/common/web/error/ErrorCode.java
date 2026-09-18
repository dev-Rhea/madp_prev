package com.madp.common.web.error;

import org.springframework.http.HttpStatus;

/**
 * 전 도메인 에러 코드. 「에러 코드」 문서와 1:1로 대응한다.
 *
 * <p><b>enum 상수명 = 에러 코드 문자열</b>이므로 {@code ErrorCode.valueOf("ERR_SC_020")}으로
 * 역변환이 되고, 문서와 코드의 불일치를 CI에서 기계적으로 검증할 수 있다.
 *
 * <p><b>900번대는 여기에 없다.</b> MRP 예외 메시지(ERR_SC_901~907)는 HTTP 에러가 아니라
 * 배치 산출 결과로 기록되는 값이다. HttpStatus를 붙이는 순간 의미가 왜곡되므로
 * {@code com.madp.domain.scm.domain.vo.MrpExceptionCode}가 따로 들고 있다.
 *
 * <p><b>운영 규칙</b>
 * <ul>
 *   <li>코드는 재사용하지 않는다. 기능이 사라져도 번호를 비워두고 새 코드를 발급한다</li>
 *   <li>기능 그룹별로 대역을 띄운다 (SC: 기준정보 001~, BOM 020~, 재고 040~, MRP 060~)</li>
 *   <li>400은 형식 오류(Bean Validation), 422는 비즈니스 규칙 위반</li>
 *   <li>409는 두 종류 — 중복 등록(UNIQUE)과 낙관적 락 충돌. 코드로 구분한다</li>
 * </ul>
 *
 * <p><b>422 상수에 대해</b> — Spring Framework 7은 RFC 9110에 맞춰 422를
 * {@code UNPROCESSABLE_CONTENT}로 개명하고 {@code UNPROCESSABLE_ENTITY}를 deprecated로
 * 표시했다. 값(422)은 같다. 여기서는 <b>구버전 이름을 유지</b>한다 — Spring Boot 4.1의
 * 의존성 호환이 확정되기 전이라, 안정 버전(Boot 3.5.x / Spring 6)으로 내릴 경우
 * {@code UNPROCESSABLE_CONTENT}는 존재하지 않아 컴파일이 깨진다. 경고는 나지만 양쪽에서
 * 빌드된다. <b>버전이 확정되면 Spring 7 쪽으로 일괄 치환한다.</b>
 */
@SuppressWarnings("deprecation")
public enum ErrorCode {

    // ---------- AUTH — 인증 · 권한 (9월) ----------
    ERR_AUTH_001(HttpStatus.UNAUTHORIZED, "인증 정보가 올바르지 않습니다"),
    ERR_AUTH_002(HttpStatus.UNAUTHORIZED, "토큰이 만료되었습니다"),
    ERR_AUTH_003(HttpStatus.UNAUTHORIZED, "유효하지 않은 토큰입니다"),
    ERR_AUTH_004(HttpStatus.UNAUTHORIZED, "로그아웃된 토큰입니다"),
    ERR_AUTH_005(HttpStatus.UNAUTHORIZED, "Refresh Token이 유효하지 않습니다"),
    ERR_AUTH_006(HttpStatus.FORBIDDEN, "접근 권한이 없습니다"),
    ERR_AUTH_007(HttpStatus.TOO_MANY_REQUESTS, "로그인 시도 횟수를 초과했습니다"),
    ERR_AUTH_008(HttpStatus.FORBIDDEN, "비활성 계정입니다"),

    // ---------- CM — 공통 마스터 ----------
    ERR_CM_001(HttpStatus.NOT_FOUND, "사양 정보를 찾을 수 없습니다"),
    ERR_CM_002(HttpStatus.CONFLICT, "이미 존재하는 사양 코드입니다"),
    ERR_CM_003(HttpStatus.NOT_FOUND, "창고 정보를 찾을 수 없습니다"),
    ERR_CM_004(HttpStatus.CONFLICT, "이미 존재하는 창고 코드입니다"),
    ERR_CM_005(HttpStatus.NOT_FOUND, "판매 채널을 찾을 수 없습니다"),
    ERR_CM_006(HttpStatus.CONFLICT, "사용 중인 마스터는 삭제할 수 없습니다"),

    // ---------- DM — 수요/판매 Planning ----------
    ERR_DM_001(HttpStatus.CONFLICT, "동일 조건의 수요계획이 이미 존재합니다"),
    ERR_DM_002(HttpStatus.NOT_FOUND, "수요계획을 찾을 수 없습니다"),
    ERR_DM_003(HttpStatus.UNPROCESSABLE_ENTITY, "확정된 계획은 수정할 수 없습니다"),
    ERR_DM_004(HttpStatus.UNPROCESSABLE_ENTITY, "확정된 계획은 삭제할 수 없습니다"),
    ERR_DM_005(HttpStatus.UNPROCESSABLE_ENTITY, "이미 확정된 계획입니다"),
    ERR_DM_006(HttpStatus.UNPROCESSABLE_ENTITY, "연결된 생산계획이 확정되어 재검토할 수 없습니다"),
    ERR_DM_007(HttpStatus.UNPROCESSABLE_ENTITY, "목표 수량은 0보다 커야 합니다"),
    ERR_DM_008(HttpStatus.UNPROCESSABLE_ENTITY, "계획 연월 형식이 올바르지 않습니다"),
    ERR_DM_009(HttpStatus.UNPROCESSABLE_ENTITY, "과거 연월에는 계획을 등록할 수 없습니다"),

    // ---------- PP — 생산계획 마스터 ----------
    ERR_PP_001(HttpStatus.NOT_FOUND, "공장 정보를 찾을 수 없습니다"),
    ERR_PP_002(HttpStatus.CONFLICT, "이미 존재하는 공장 코드입니다"),
    ERR_PP_003(HttpStatus.NOT_FOUND, "라인 정보를 찾을 수 없습니다"),
    ERR_PP_004(HttpStatus.UNPROCESSABLE_ENTITY, "일일 생산능력은 0보다 커야 합니다"),
    ERR_PP_005(HttpStatus.CONFLICT, "해당 기간 캘린더가 이미 등록되어 있습니다"),
    ERR_PP_006(HttpStatus.UNPROCESSABLE_ENTITY, "캘린더 기간이 유효하지 않습니다"),
    ERR_PP_007(HttpStatus.UNPROCESSABLE_ENTITY, "가동일 계산 한계를 초과했습니다"),

    // ---------- PP — 생산계획 ----------
    ERR_PP_010(HttpStatus.NOT_FOUND, "생산계획을 찾을 수 없습니다"),
    ERR_PP_011(HttpStatus.UNPROCESSABLE_ENTITY, "확정된 생산계획은 수정할 수 없습니다"),
    ERR_PP_012(HttpStatus.UNPROCESSABLE_ENTITY, "이미 확정된 생산계획입니다"),
    ERR_PP_013(HttpStatus.UNPROCESSABLE_ENTITY, "수요계획이 확정되지 않았습니다"),
    ERR_PP_014(HttpStatus.UNPROCESSABLE_ENTITY, "라인 생산능력을 초과합니다"),
    ERR_PP_015(HttpStatus.UNPROCESSABLE_ENTITY, "비가동일에는 생산계획을 세울 수 없습니다"),
    ERR_PP_016(HttpStatus.UNPROCESSABLE_ENTITY, "계획 동결 구간입니다"),

    // ---------- PP — 생산순서 ----------
    ERR_PP_020(HttpStatus.NOT_FOUND, "생산순서를 찾을 수 없습니다"),
    ERR_PP_021(HttpStatus.UNPROCESSABLE_ENTITY, "유효하지 않은 상태 전이입니다"),
    ERR_PP_022(HttpStatus.UNPROCESSABLE_ENTITY, "진행 중인 오더는 순서를 변경할 수 없습니다"),
    ERR_PP_023(HttpStatus.CONFLICT, "다른 사용자가 먼저 수정했습니다"),
    ERR_PP_024(HttpStatus.UNPROCESSABLE_ENTITY, "순서 제약 규칙을 위반합니다"),
    ERR_PP_025(HttpStatus.INTERNAL_SERVER_ERROR, "순번 채번 공간이 소진되었습니다"),
    ERR_PP_026(HttpStatus.BAD_REQUEST, "커서 값이 유효하지 않습니다"),
    ERR_PP_027(HttpStatus.CONFLICT, "이미 생산순서가 생성된 계획입니다"),

    // ---------- SC — 기준정보 ----------
    ERR_SC_001(HttpStatus.NOT_FOUND, "품목을 찾을 수 없습니다"),
    ERR_SC_002(HttpStatus.CONFLICT, "이미 존재하는 품목 코드입니다"),
    ERR_SC_003(HttpStatus.UNPROCESSABLE_ENTITY, "유효하지 않은 품목 유형입니다"),
    ERR_SC_004(HttpStatus.UNPROCESSABLE_ENTITY, "리드타임은 0 이상이어야 합니다"),
    ERR_SC_005(HttpStatus.UNPROCESSABLE_ENTITY, "Lot Sizing 정책에 필요한 값이 누락되었습니다"),
    ERR_SC_006(HttpStatus.CONFLICT, "사용 중인 품목은 삭제할 수 없습니다"),

    // ---------- SC — BOM ----------
    ERR_SC_020(HttpStatus.UNPROCESSABLE_ENTITY, "BOM 순환 참조가 발생합니다"),
    ERR_SC_021(HttpStatus.UNPROCESSABLE_ENTITY, "자기 자신을 하위 품목으로 등록할 수 없습니다"),
    ERR_SC_022(HttpStatus.UNPROCESSABLE_ENTITY, "원자재는 상위 품목이 될 수 없습니다"),
    ERR_SC_023(HttpStatus.UNPROCESSABLE_ENTITY, "소요량은 0보다 커야 합니다"),
    ERR_SC_024(HttpStatus.UNPROCESSABLE_ENTITY, "스크랩률은 0 이상 1 미만이어야 합니다"),
    ERR_SC_025(HttpStatus.CONFLICT, "동일 하위 품목이 중복 등록되었습니다"),
    ERR_SC_026(HttpStatus.UNPROCESSABLE_ENTITY, "BOM 유효기간이 중복됩니다"),
    ERR_SC_027(HttpStatus.UNPROCESSABLE_ENTITY, "BOM 전개 최대 깊이를 초과했습니다"),

    // ---------- SC — 재고 ----------
    ERR_SC_040(HttpStatus.NOT_FOUND, "재고 정보를 찾을 수 없습니다"),
    ERR_SC_041(HttpStatus.UNPROCESSABLE_ENTITY, "재고가 음수가 될 수 없습니다"),
    ERR_SC_042(HttpStatus.UNPROCESSABLE_ENTITY, "조정 수량이 0입니다"),

    // ---------- SC — MRP ----------
    ERR_SC_060(HttpStatus.NOT_FOUND, "MRP 대상 생산계획이 존재하지 않습니다"),
    ERR_SC_061(HttpStatus.UNPROCESSABLE_ENTITY, "확정되지 않은 생산계획입니다"),
    ERR_SC_062(HttpStatus.CONFLICT, "이미 실행 중인 MRP 배치가 있습니다"),
    ERR_SC_063(HttpStatus.UNPROCESSABLE_ENTITY, "Low-Level Code 재계산이 필요합니다"),
    ERR_SC_064(HttpStatus.NOT_FOUND, "MRP 결과를 찾을 수 없습니다"),
    ERR_SC_065(HttpStatus.UNPROCESSABLE_ENTITY, "BOM 정보가 없어 전개할 수 없습니다"),
    ERR_SC_066(HttpStatus.UNPROCESSABLE_ENTITY, "조회 기간이 유효하지 않습니다"),
    ERR_SC_067(HttpStatus.BAD_REQUEST, "커서 값이 유효하지 않습니다"),
    ERR_SC_068(HttpStatus.NOT_FOUND, "MRP 실행 회차를 찾을 수 없습니다"),

    // ---------- PU — 구매 (9월) ----------
    ERR_PU_001(HttpStatus.NOT_FOUND, "공급업체를 찾을 수 없습니다"),
    ERR_PU_002(HttpStatus.CONFLICT, "이미 존재하는 공급업체 코드입니다"),
    ERR_PU_010(HttpStatus.CONFLICT, "동일 구매요청이 처리 중입니다"),
    ERR_PU_011(HttpStatus.NOT_FOUND, "구매요청을 찾을 수 없습니다"),
    ERR_PU_012(HttpStatus.UNPROCESSABLE_ENTITY, "발주가 확정되어 취소할 수 없습니다"),
    ERR_PU_020(HttpStatus.NOT_FOUND, "발주를 찾을 수 없습니다"),
    ERR_PU_021(HttpStatus.UNPROCESSABLE_ENTITY, "이미 확정된 발주입니다"),
    ERR_PU_022(HttpStatus.UNPROCESSABLE_ENTITY, "입고 이력이 있어 취소할 수 없습니다"),
    ERR_PU_030(HttpStatus.UNPROCESSABLE_ENTITY, "확정되지 않은 발주는 입고할 수 없습니다"),
    ERR_PU_031(HttpStatus.UNPROCESSABLE_ENTITY, "입고 수량이 발주 수량을 초과합니다"),
    ERR_PU_040(HttpStatus.UNPROCESSABLE_ENTITY, "검수 수량이 입고 수량과 맞지 않습니다"),

    // ---------- LC — Asset Life Cycle (9월) ----------
    ERR_LC_001(HttpStatus.CONFLICT, "이미 존재하는 시리얼 번호입니다"),
    ERR_LC_002(HttpStatus.NOT_FOUND, "자산을 찾을 수 없습니다"),
    ERR_LC_003(HttpStatus.UNPROCESSABLE_ENTITY, "유효하지 않은 이력 이벤트 유형입니다"),
    ERR_LC_004(HttpStatus.UNPROCESSABLE_ENTITY, "이벤트 발생 시각이 미래입니다"),

    // ---------- BATCH — 배치 공통 ----------
    ERR_BATCH_001(HttpStatus.NOT_FOUND, "배치 실행 정보를 찾을 수 없습니다"),
    ERR_BATCH_002(HttpStatus.CONFLICT, "이미 실행 중인 배치입니다"),
    ERR_BATCH_003(HttpStatus.UNPROCESSABLE_ENTITY, "재시작할 수 없는 상태입니다"),
    ERR_BATCH_004(HttpStatus.UNPROCESSABLE_ENTITY, "중단할 수 없는 상태입니다"),
    ERR_BATCH_005(HttpStatus.UNPROCESSABLE_ENTITY, "배치 파라미터가 유효하지 않습니다"),
    ERR_BATCH_006(HttpStatus.INTERNAL_SERVER_ERROR, "배치 실행 중 오류가 발생했습니다"),

    // ---------- SYS — 시스템 공통 ----------
    ERR_SYS_001(HttpStatus.BAD_REQUEST, "요청 값이 올바르지 않습니다"),
    ERR_SYS_002(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다"),
    ERR_SYS_003(HttpStatus.SERVICE_UNAVAILABLE, "일시적으로 서비스를 사용할 수 없습니다"),
    ERR_SYS_004(HttpStatus.GATEWAY_TIMEOUT, "응답 시간이 초과되었습니다"),
    ERR_SYS_005(HttpStatus.CONFLICT, "중복 요청입니다"),
    ERR_SYS_006(HttpStatus.TOO_MANY_REQUESTS, "요청이 너무 많습니다"),
    ERR_SYS_007(HttpStatus.NOT_FOUND, "요청한 리소스를 찾을 수 없습니다"),
    ERR_SYS_008(HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 메서드입니다"),
    ERR_SYS_009(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 Content-Type입니다");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    ErrorCode(HttpStatus httpStatus, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus httpStatus() {
        return httpStatus;
    }

    public String defaultMessage() {
        return defaultMessage;
    }

    /** 코드 문자열. 상수명과 동일하다. */
    public String code() {
        return name();
    }

    /**
     * 도메인 서비스가 들고 있던 문자열 코드를 enum으로 되돌린다.
     *
     * <p>순수 도메인 서비스는 common-web에 의존하지 않으려고 문자열만 들고 있다.
     * application 계층이 이 메서드로 변환한다.
     *
     * @throws IllegalArgumentException 정의되지 않은 코드
     */
    public static ErrorCode from(String code) {
        return valueOf(code);
    }
}
