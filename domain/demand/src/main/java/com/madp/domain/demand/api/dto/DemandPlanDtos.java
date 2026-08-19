package com.madp.domain.demand.api.dto;

import com.madp.domain.demand.domain.entity.DemandPlan;
import com.madp.domain.demand.domain.entity.DemandPlanStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;

/** 수요계획 요청·응답. */
public final class DemandPlanDtos {

    private DemandPlanDtos() {
    }

    /**
     * 등록 요청.
     *
     * <p>{@code yearMonth}를 문자열이 아니라 {@link YearMonth}로 받는다. 형식 오류
     * (ERR_DM_008)를 Bean Validation 단계에서 400으로 걸러 서비스까지 오지 않게 한다.
     */
    public record DemandPlanCreateRequest(
            @NotNull Long salesChannelId,
            @NotNull Long itemId,
            Long variantId,
            @NotNull @DateTimeFormat(pattern = "yyyy-MM") YearMonth yearMonth,
            @NotNull @Positive BigDecimal targetQty) {
    }

    /**
     * 수정 요청.
     *
     * <p>목표 수량만 담는다. 채널·품목·사양·연월은 UNIQUE 키이고, 그걸 바꾸려는 것은
     * 사실상 다른 계획이므로 삭제 후 재등록이 맞다.
     */
    public record DemandPlanUpdateRequest(
            @NotNull @Positive BigDecimal targetQty) {
    }

    /**
     * @param unconsumedForecast 아직 소진되지 않은 예측량. 총수요 계산의 입력이라
     *                           계획자가 바로 확인할 수 있게 함께 노출한다
     */
    public record DemandPlanResponse(
            Long demandPlanId,
            Long salesChannelId,
            Long itemId,
            Long variantId,
            String yearMonth,
            BigDecimal targetQty,
            BigDecimal consumedQty,
            BigDecimal unconsumedForecast,
            DemandPlanStatus status,
            Instant confirmedAt,
            Long version) {

        public static DemandPlanResponse from(DemandPlan plan) {
            return new DemandPlanResponse(
                    plan.getId(),
                    plan.getSalesChannelId(),
                    plan.getItemId(),
                    plan.getVariantId(),
                    plan.getYearMonth().toString(),
                    plan.getTargetQty(),
                    plan.getConsumedQty(),
                    plan.unconsumedForecast(),
                    plan.getStatus(),
                    plan.getConfirmedAt(),
                    plan.getVersion());
        }
    }
}
