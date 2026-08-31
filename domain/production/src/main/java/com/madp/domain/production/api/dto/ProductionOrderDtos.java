package com.madp.domain.production.api.dto;

import com.madp.domain.production.application.ProductionSequenceService.GenerateReport;
import com.madp.domain.production.application.ProductionSequenceService.LineReport;
import com.madp.domain.production.domain.entity.ProductionOrder;
import com.madp.domain.production.domain.entity.ProductionOrderStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 생산순서 요청·응답. API 명세서 3.3. */
public final class ProductionOrderDtos {

    private ProductionOrderDtos() {
    }

    /**
     * 목록·상세 공통 응답.
     *
     * @param version 순번 변경 요청에 그대로 되돌려 보내야 하는 값. 없으면 낙관적 락이
     *                동작하지 않아 마지막 저장이 앞선 것을 조용히 덮는다
     */
    public record ProductionOrderResponse(
            Long productionOrderId,
            Long productionPlanId,
            Long plantId,
            Long lineId,
            Long itemId,
            Long variantId,
            LocalDate planDate,
            BigDecimal qty,
            Long sequenceNo,
            String setupGroup,
            String optionCode,
            LocalDateTime plannedStart,
            LocalDateTime plannedEnd,
            ProductionOrderStatus status,
            Long version) {

        public static ProductionOrderResponse from(ProductionOrder order) {
            return new ProductionOrderResponse(
                    order.getId(), order.getProductionPlanId(), order.getPlantId(),
                    order.getLineId(), order.getItemId(), order.getVariantId(),
                    order.getPlanDate(), order.getQty(), order.getSequenceNo(),
                    order.getSetupGroup(), order.getOptionCode(),
                    order.getPlannedStart(), order.getPlannedEnd(),
                    order.getStatus(), order.getVersion());
        }
    }

    /**
     * 순번 변경 요청.
     *
     * @param previousSequenceNo 옮길 자리 <b>앞</b> 항목의 순번. 맨 앞으로 옮기면 0
     * @param nextSequenceNo     옮길 자리 <b>뒤</b> 항목의 순번. 맨 뒤로 옮기면 null
     * @param version            클라이언트가 본 버전. 서버와 다르면 409
     */
    public record ResequenceRequest(
            @NotNull @PositiveOrZero Long previousSequenceNo,
            Long nextSequenceNo,
            @NotNull Long version) {
    }

    public record ChangeStatusRequest(
            @NotNull ProductionOrderStatus status,
            @NotNull Long version) {
    }

    public record GenerateRequest(
            @NotNull Long plantId,
            @NotNull LocalDate planDate) {
    }

    /**
     * 순서 생성 결과.
     *
     * <p><b>셋업 전환 감소를 함께 돌려준다.</b> 순서를 바꿨다는 사실만으로는 무엇이
     * 나아졌는지 알 수 없다. 데모에서 설명할 숫자가 이것이다.
     */
    public record GenerateResponse(
            Long plantId,
            LocalDate planDate,
            int orderCount,
            int totalSetupChangesAvoided,
            List<LineSummary> lines) {

        public static GenerateResponse from(GenerateReport report) {
            return new GenerateResponse(
                    report.plantId(), report.planDate(), report.orderCount(),
                    report.totalSetupChangesAvoided(),
                    report.lines().stream().map(LineSummary::from).toList());
        }
    }

    /**
     * @param baselineSetupChanges 그룹핑 없이 EDD만 적용했을 때. 기준선이 없으면
     *                             "줄였다"는 주장에 근거가 없다
     * @param pulledForward        앞으로 당겨진 건수. 납기를 얼마나 양보했는지
     */
    public record LineSummary(
            long lineId,
            int orderCount,
            int setupChanges,
            int baselineSetupChanges,
            int reductionPercent,
            int pulledForward) {

        static LineSummary from(LineReport report) {
            return new LineSummary(report.lineId(), report.orderCount(),
                    report.setupChanges(), report.baselineSetupChanges(),
                    report.reductionPercent(), report.pulledForward());
        }
    }
}
