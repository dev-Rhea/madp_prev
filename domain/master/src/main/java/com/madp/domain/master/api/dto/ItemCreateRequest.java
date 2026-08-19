package com.madp.domain.master.api.dto;

import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.domain.master.domain.entity.ItemType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 품목 등록 요청.
 *
 * <p>형식 검증은 Bean Validation(400 / ERR_SYS_001), 비즈니스 규칙은 엔티티(422)가 맡는다.
 * 예를 들어 "리드타임이 숫자인가"는 여기서, "FOQ인데 lotSize가 비었는가"는 엔티티에서 본다.
 */
public record ItemCreateRequest(
        @NotBlank @Size(max = 50) String itemCode,
        @NotBlank @Size(max = 200) String name,
        @NotNull ItemType itemType,
        @Size(max = 10) String unit,
        Long plantId,
        @PositiveOrZero Integer leadTimeDays,
        LotSizingPolicy lotSizingPolicy,
        @PositiveOrZero BigDecimal lotSize,
        @PositiveOrZero Integer poqPeriods,
        @PositiveOrZero BigDecimal moq,
        @PositiveOrZero BigDecimal roundingValue,
        @PositiveOrZero BigDecimal safetyStock,
        @Size(max = 50) String setupGroup,
        Long supplierId) {
}
