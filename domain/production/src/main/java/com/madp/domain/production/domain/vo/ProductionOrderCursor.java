package com.madp.domain.production.domain.vo;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/**
 * 생산순서 목록의 커서. {@code (sequence_no, production_order_id)}를 담는다.
 *
 * <p><b>왜 순번만으로는 안 되는가.</b> 순번은 <b>라인·일자 안에서만</b> 유일하다.
 * 라인을 지정하지 않고 공장 전체를 훑으면 서로 다른 라인의 1000번이 함께 나오므로
 * 순번만으로는 페이지 경계가 정해지지 않는다. PK를 동점 처리 기준으로 붙인다.
 *
 * <p>조회가 항상 {@code (plant, plan_date)}로 좁혀지므로 날짜는 커서에 넣지 않는다 —
 * 필터에 이미 고정되어 있는 값을 커서에 또 넣을 이유가 없다.
 */
public record ProductionOrderCursor(long sequenceNo, long productionOrderId) {

    private static final String SEPARATOR = "|";

    /** 다음 요청에 그대로 넘길 문자열. */
    public String encode() {
        String raw = sequenceNo + SEPARATOR + productionOrderId;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @return 첫 페이지면 null
     * @throws BusinessException 해독 불가 (ERR_PP_026)
     */
    public static ProductionOrderCursor decode(String encoded) {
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
            return new ProductionOrderCursor(
                    Long.parseLong(raw.substring(0, separator)),
                    Long.parseLong(raw.substring(separator + 1)));
        } catch (IllegalArgumentException e) {
            // 원인을 나누어 알려주지 않는다. 클라이언트가 할 수 있는 조치는 하나뿐이다
            throw new BusinessException(ErrorCode.ERR_PP_026).with("cursor", encoded);
        }
    }

    public static ProductionOrderCursor of(Long sequenceNo, Long productionOrderId) {
        Objects.requireNonNull(sequenceNo, "sequenceNo must not be null");
        Objects.requireNonNull(productionOrderId, "productionOrderId must not be null");
        return new ProductionOrderCursor(sequenceNo, productionOrderId);
    }
}
