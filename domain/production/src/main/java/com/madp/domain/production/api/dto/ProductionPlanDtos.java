package com.madp.domain.production.api.dto;

import com.madp.domain.production.domain.entity.ProductionPlan;
import com.madp.domain.production.domain.entity.ProductionPlanStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;

/** 생산계획 요청·응답. */
public final class ProductionPlanDtos {

    private ProductionPlanDtos() {
    }

    /**
     * 등록 요청.
     *
     * <p>{@code lineId}는 선택이다 — 라인 배정 전에도 계획을 잡을 수 있다.
     * 지정한 경우에만 CAPA를 검증한다.
     */
    public record ProductionPlanCreateRequest(
            @NotNull Long plantId,
            Long lineId,
            @NotNull Long itemId,
            Long variantId,
            Long demandPlanId,
            @NotNull @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate planDate,
            @NotNull @Positive BigDecimal plannedQty) {
    }

    /** 수정 요청. 날짜·품목은 바꾸지 않는다 — 그건 다른 계획이다. */
    public record ProductionPlanUpdateRequest(
            Long lineId,
            @NotNull @Positive BigDecimal plannedQty) {
    }

    /** 월→일 분배 요청 — {@code POST /production-plans/explode}. */
    public record PlanExplodeRequest(
            @NotNull Long plantId,
            @NotNull @DateTimeFormat(pattern = "yyyy-MM") YearMonth yearMonth) {
    }

    public record ProductionPlanResponse(
            Long productionPlanId,
            Long plantId,
            Long lineId,
            Long itemId,
            Long variantId,
            Long demandPlanId,
            LocalDate planDate,
            BigDecimal plannedQty,
            ProductionPlanStatus status,
            Instant confirmedAt,
            Long version) {

        public static ProductionPlanResponse from(ProductionPlan plan) {
            return new ProductionPlanResponse(
                    plan.getId(), plan.getPlantId(), plan.getLineId(), plan.getItemId(),
                    plan.getVariantId(), plan.getDemandPlanId(), plan.getPlanDate(),
                    plan.getPlannedQty(), plan.getStatus(), plan.getConfirmedAt(),
                    plan.getVersion());
        }
    }
}
