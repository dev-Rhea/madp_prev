package com.madp.domain.master.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * BOM 등록 요청 — {@code POST /api/v1/boms}.
 *
 * <p>구성품을 한 번에 넘긴다. 하나라도 검증에 실패하면 전부 저장되지 않는다.
 */
public record BomRegisterRequest(
        @NotNull Long parentItemId,
        @NotEmpty @Valid List<BomComponentRequest> components) {
}
