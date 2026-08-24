package com.madp.domain.scm.domain.vo;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Objects;

/**
 * MRP 결과 목록의 커서. {@code (require_date, mrp_result_id)}를 담는다.
 *
 * <p><b>왜 두 값인가.</b> 같은 소요일에 결과 행이 수백 건씩 있으므로 날짜만으로는 페이지
 * 경계가 정해지지 않는다. PK를 동점 처리 기준으로 붙여야 순서가 유일해지고, 그래야
 * {@code WHERE (require_date, mrp_result_id) > (?, ?)}가 행을 빠뜨리거나 겹치지 않는다.
 *
 * <p><b>Base64로 감싸는 이유는 감추기 위해서가 아니다.</b> 클라이언트가 커서를 뜯어 고쳐
 * 보내면 그 순간 그 값은 서버 정렬 키와 맞지 않는 임의의 좌표가 된다. 불투명하게 두면
 * "그대로 돌려보내는 값"이라는 계약이 분명해진다.
 */
public record MrpResultCursor(LocalDate requireDate, long mrpResultId) {

    private static final String SEPARATOR = "|";

    public MrpResultCursor {
        Objects.requireNonNull(requireDate, "requireDate must not be null");
    }

    /** 다음 요청에 그대로 넘길 문자열. */
    public String encode() {
        String raw = requireDate + SEPARATOR + mrpResultId;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @param encoded 이전 응답의 {@code nextCursor}. null이거나 비어 있으면 첫 페이지
     * @return 첫 페이지면 null
     * @throws BusinessException 해독할 수 없는 값 (ERR_SC_067)
     */
    public static MrpResultCursor decode(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return null;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(encoded),
                    StandardCharsets.UTF_8);
            int separator = raw.indexOf(SEPARATOR);
            if (separator < 0) {
                throw new IllegalArgumentException("missing separator");
            }
            return new MrpResultCursor(
                    LocalDate.parse(raw.substring(0, separator)),
                    Long.parseLong(raw.substring(separator + 1)));
        } catch (IllegalArgumentException | DateTimeParseException e) {
            // 원인을 그대로 노출하지 않는다 — 클라이언트가 할 수 있는 조치는 하나뿐이다
            throw new BusinessException(ErrorCode.ERR_SC_067).with("cursor", encoded);
        }
    }
}
