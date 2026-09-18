package com.madp.domain.production.domain.entity;

import com.madp.common.event.ProductionPlanConfirmedEvent;
import com.madp.common.jpa.BaseTimeEntity;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 생산계획 (MPS) — 라인·품목·날짜 단위의 계획 수량.
 *
 * <p><b>일 단위다.</b> 수요계획이 월 단위인 것과 대비된다. 월 계획을 가동일에 분배한
 * 결과가 이 행들이고, 그 분배가 {@code DailyPlanDistributor}다.
 *
 * <p><b>확정은 MRP의 트리거다.</b> 확정 이벤트를 받아 자재 소요를 계산하므로,
 * 확정 후 수정을 허용하면 MRP가 이미 지나간 계획을 근거로 돌게 된다.
 *
 * <p><b>{@code lineId}는 nullable이다.</b> 월→일 분배로 생성된 계획은 아직 라인이
 * 배정되지 않은 상태다 — 어느 라인에서 만들지는 능력 검토(RCCP, 9월)를 거쳐 정한다.
 * 수동 등록 시에는 라인을 지정하고, 그때만 CAPA를 검증한다.
 */
@Entity
@Table(
        name = "production_plan",
        schema = "production_db",
        indexes = {
                @Index(name = "idx_pp_line_date", columnList = "line_id, plan_date, status"),
                @Index(name = "idx_pp_item_date", columnList = "item_id, plan_date")
        })
public class ProductionPlan extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "production_plan_id")
    private Long id;

    @Column(name = "plant_id", nullable = false)
    private Long plantId;

    /** 미배정 허용. 월→일 분배 결과는 라인이 아직 정해지지 않았다. */
    @Column(name = "line_id")
    private Long lineId;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Column(name = "variant_id")
    private Long variantId;

    /** 근거 수요계획. 스키마 간 FK는 걸지 않는다. */
    @Column(name = "demand_plan_id")
    private Long demandPlanId;

    @Column(name = "plan_date", nullable = false)
    private LocalDate planDate;

    @Column(name = "planned_qty", nullable = false, precision = 15, scale = 3)
    private BigDecimal plannedQty;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ProductionPlanStatus status = ProductionPlanStatus.DRAFT;

    /** 계획 동결 구간. 8월에는 저장만 하고 검증하지 않는다 (ERR_PP_016은 9월). */
    @Column(name = "frozen_until")
    private LocalDate frozenUntil;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Version
    @Column(name = "version")
    private Long version;

    protected ProductionPlan() {
    }

    private ProductionPlan(Long plantId, Long lineId, Long itemId, Long variantId,
                           Long demandPlanId, LocalDate planDate, BigDecimal plannedQty) {
        this.plantId = plantId;
        this.lineId = lineId;
        this.itemId = itemId;
        this.variantId = variantId;
        this.demandPlanId = demandPlanId;
        this.planDate = planDate;
        this.plannedQty = plannedQty;
    }

    /**
     * @throws BusinessException 필수값 누락, 계획 수량 오류
     */
    public static ProductionPlan create(Long plantId, Long lineId, Long itemId, Long variantId,
                                        Long demandPlanId, LocalDate planDate,
                                        BigDecimal plannedQty) {
        requireValue(plantId, "plantId");
        requireValue(itemId, "itemId");
        requireValue(planDate, "planDate");
        validatePlannedQty(plannedQty);

        return new ProductionPlan(plantId, lineId, itemId, variantId,
                demandPlanId, planDate, plannedQty);
    }

    /**
     * 수정. DRAFT에서만 가능하다.
     *
     * @throws BusinessException 확정 상태 (ERR_PP_011)
     */
    public void update(Long lineId, BigDecimal plannedQty) {
        requireDraft(ErrorCode.ERR_PP_011);
        validatePlannedQty(plannedQty);
        this.lineId = lineId;
        this.plannedQty = plannedQty;
    }

    /** 라인 배정. 능력 검토 후 정해진다. */
    public void assignLine(Long lineId) {
        requireDraft(ErrorCode.ERR_PP_011);
        this.lineId = lineId;
    }

    /**
     * @throws BusinessException 확정 상태 (ERR_PP_011)
     */
    public void requireDeletable() {
        requireDraft(ErrorCode.ERR_PP_011);
    }

    /**
     * 확정. 이벤트는 {@link #confirmedEvent()}로 따로 만든다.
     *
     * <p>여기서 이벤트를 만들어 돌려주던 때는 버전이 확정 전 값이었다 — 낙관적 락 버전은
     * flush 때 올라간다. 호출자가 저장·flush한 뒤에 이벤트를 만들어야 봉투의 버전이 맞다.
     *
     * @param confirmedAt 확정 시각 (UTC)
     * @throws BusinessException     이미 확정됨 (ERR_PP_012)
     * @throws IllegalStateException 영속화 전 호출
     */
    public void confirm(Instant confirmedAt) {
        if (id == null) {
            throw new IllegalStateException(
                    "cannot confirm a production plan that was never persisted");
        }
        if (status.isConfirmed()) {
            throw new BusinessException(ErrorCode.ERR_PP_012).with("productionPlanId", id);
        }
        this.status = ProductionPlanStatus.CONFIRMED;
        this.confirmedAt = confirmedAt;
    }

    /**
     * 확정 이벤트 — MRP 트리거. flush 뒤에 불러야 버전이 확정 후 값이다.
     *
     * @throws IllegalStateException 확정 전 호출
     */
    public ProductionPlanConfirmedEvent confirmedEvent() {
        if (!status.isConfirmed()) {
            throw new IllegalStateException("production plan " + id + " is not confirmed");
        }
        return new ProductionPlanConfirmedEvent(
                id, version, plantId, lineId, itemId, variantId,
                planDate, plannedQty, confirmedAt);
    }

    public void freezeUntil(LocalDate frozenUntil) {
        this.frozenUntil = frozenUntil;
    }

    /** 라인이 배정되었는지. 미배정 계획은 CAPA 검증 대상이 아니다. */
    public boolean hasLine() {
        return lineId != null;
    }

    private void requireDraft(ErrorCode code) {
        if (status.isConfirmed()) {
            throw new BusinessException(code).with("productionPlanId", id);
        }
    }

    private static void validatePlannedQty(BigDecimal plannedQty) {
        if (plannedQty == null || plannedQty.signum() <= 0) {
            throw new BusinessException(ErrorCode.ERR_DM_007, "plannedQty must be positive")
                    .onField("plannedQty")
                    .with("plannedQty", String.valueOf(plannedQty));
        }
    }

    private static void requireValue(Object value, String field) {
        if (value == null) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, field + " is required")
                    .onField(field);
        }
    }

    public Long getId() {
        return id;
    }

    public Long getPlantId() {
        return plantId;
    }

    public Long getLineId() {
        return lineId;
    }

    public Long getItemId() {
        return itemId;
    }

    public Long getVariantId() {
        return variantId;
    }

    public Long getDemandPlanId() {
        return demandPlanId;
    }

    public LocalDate getPlanDate() {
        return planDate;
    }

    public BigDecimal getPlannedQty() {
        return plannedQty;
    }

    public ProductionPlanStatus getStatus() {
        return status;
    }

    public LocalDate getFrozenUntil() {
        return frozenUntil;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public Long getVersion() {
        return version;
    }
}
