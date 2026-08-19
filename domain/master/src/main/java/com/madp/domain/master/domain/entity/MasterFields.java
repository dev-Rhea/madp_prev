package com.madp.domain.master.domain.entity;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;

/**
 * 마스터 엔티티들이 공유하는 필드 검증.
 *
 * <p>코드·이름 검증이 다섯 군데에서 반복되므로 한 곳에 모은다. 형식 오류이므로
 * ERR_SYS_001(400)이다 — 비즈니스 규칙 위반(422)과 구분한다.
 */
final class MasterFields {

    private MasterFields() {
    }

    static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, field + " must not be blank")
                    .onField(field);
        }
    }

    static void requireId(Long value, String field) {
        if (value == null) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, field + " is required")
                    .onField(field);
        }
    }
}
