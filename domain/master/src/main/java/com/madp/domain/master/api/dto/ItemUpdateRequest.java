package com.madp.domain.master.api.dto;

import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.domain.master.domain.entity.ItemType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 품목 수정 요청.
 *
 * <p><b>{@code itemCode}가 없다.</b> 외부 시스템과 계획 이력이 코드로 품목을 식별하므로
 * 변경을 허용하지 않는다. 바꿔야 한다면 신규 등록 + 논리 삭제가 맞다.
 */
public record ItemUpdateRequest(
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
