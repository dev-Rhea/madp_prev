package com.madp.domain.demand.domain.entity;

import com.madp.common.event.DemandPlanConfirmedEvent;
import com.madp.common.jpa.BaseTimeEntity;
import com.madp.common.jpa.YearMonthConverter;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;

/**
 * 수요계획 — 판매채널·품목·사양·연월 단위의 목표 수량.
 *
 * <p><b>{@code consumedQty}가 이중 계상을 막는다.</b> 예측 5,000대에 확정 주문 3,000대가
 * 들어오면 그 3,000대는 이미 예측에 포함된 물량이다. 소진량을 따로 들고 있지 않으면
 * 8,000대를 만들게 된다. (Forecast Consumption — 「날짜·수량 계산 규칙」 9장)
 *
 * <p><b>확정 후에는 수정·삭제할 수 없다.</b> 생산계획이 확정된 수요를 근거로 세워지므로,
 * 뒤에서 바뀌면 계획의 근거가 사라진다. 되돌리려면 재검토(reopen)를 거쳐야 하는데
 * 그건 9월 몫이다.
 */
@Entity
@Table(
        name = "demand_plan",
        schema = "demand_db",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_demand_plan_channel_item_variant_month",
                columnNames = {"sales_channel_id", "item_id", "variant_id", "year_month"}),
        indexes = @Index(
                name = "idx_dp_item_month",
                columnList = "item_id, year_month, status"))
public class DemandPlan extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "demand_plan_id")
    private Long id;

    @Column(name = "sales_channel_id", nullable = false)
    private Long salesChannelId;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    /** 사양 미지정 허용. 품목 전체 수요를 잡는 경우다. */
    @Column(name = "variant_id")
    private Long variantId;

    @Convert(converter = YearMonthConverter.class)
    @Column(name = "year_month", nullable = false, length = 7)
    private YearMonth yearMonth;

    @Column(name = "target_qty", nullable = false, precision = 15, scale = 3)
    private BigDecimal targetQty;

    /** 확정 수요가 소진한 예측량. Forecast Consumption의 입력이다. */
    @Column(name = "consumed_qty", nullable = false, precision = 15, scale = 3)
    private BigDecimal consumedQty = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private DemandPlanStatus status = DemandPlanStatus.DRAFT;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Version
    @Column(name = "version")
    private Long version;

    protected DemandPlan() {
    }

    private DemandPlan(Long salesChannelId, Long itemId, Long variantId,
                       YearMonth yearMonth, BigDecimal targetQty) {
        this.salesChannelId = salesChannelId;
        this.itemId = itemId;
        this.variantId = variantId;
        this.yearMonth = yearMonth;
        this.targetQty = targetQty;
    }

    /**
     * @param currentMonth 오늘이 속한 연월. 과거 등록 판정 기준이다.
     *                     엔티티가 {@code YearMonth.now()}를 부르면 테스트가 실제 시각에
     *                     의존하고, 다공장 전환 시 Plant timezone 주입 지점이 사라진다
     * @throws BusinessException 수량 오류(ERR_DM_007), 과거 연월(ERR_DM_009)
     */
    public static DemandPlan create(Long salesChannelId, Long itemId, Long variantId,
                                    YearMonth yearMonth, BigDecimal targetQty,
                                    YearMonth currentMonth) {
        requireId(salesChannelId, "salesChannelId");
        requireId(itemId, "itemId");
        if (yearMonth == null) {
            throw new BusinessException(ErrorCode.ERR_DM_008).onField("yearMonth");
        }
        validateTargetQty(targetQty);
        validateNotPast(yearMonth, currentMonth);

        return new DemandPlan(salesChannelId, itemId, variantId, yearMonth, targetQty);
    }

    /**
     * 목표 수량 수정. DRAFT 상태에서만 가능하다.
     *
     * <p>채널·품목·사양·연월은 바꾸지 않는다 — 그건 UNIQUE 키이고, 바꾸려는 것은
     * 사실상 다른 계획이다. 삭제 후 재등록이 맞다.
     *
     * @throws BusinessException 확정 상태 (ERR_DM_003), 수량 오류 (ERR_DM_007)
     */
    public void changeTargetQty(BigDecimal targetQty) {
        if (status.isConfirmed()) {
            throw new BusinessException(ErrorCode.ERR_DM_003).with("demandPlanId", id);
        }
        validateTargetQty(targetQty);
        this.targetQty = targetQty;
    }

    /**
     * @throws BusinessException 확정 상태 (ERR_DM_004)
     */
    public void requireDeletable() {
        if (status.isConfirmed()) {
            throw new BusinessException(ErrorCode.ERR_DM_004).with("demandPlanId", id);
        }
    }

    /**
     * 확정. 생산계획 수립의 근거가 된다.
     *
     * @param confirmedAt 확정 시각 (UTC). 호출자가 넘긴다
     * @return 발행할 이벤트
     * @throws BusinessException 이미 확정됨 (ERR_DM_005)
     */
    public DemandPlanConfirmedEvent confirm(Instant confirmedAt) {
        if (id == null) {
            // 식별자 없는 애그리거트의 이벤트는 구독자가 무엇을 가리키는지 알 수 없다.
            // 비즈니스 오류가 아니라 호출 순서 실수이므로 계약 위반으로 다룬다
            throw new IllegalStateException("cannot confirm a demand plan that was never persisted");
        }
        if (status.isConfirmed()) {
            throw new BusinessException(ErrorCode.ERR_DM_005).with("demandPlanId", id);
        }
        this.status = DemandPlanStatus.CONFIRMED;
        this.confirmedAt = confirmedAt;

        return new DemandPlanConfirmedEvent(
                id, version, salesChannelId, itemId, variantId,
                yearMonth.toString(), targetQty, confirmedAt);
    }

    /**
     * 확정 수요가 예측을 소진한다.
     *
     * <p>소진량은 목표 수량을 넘을 수 없다. 예측보다 더 깎을 수는 없기 때문이다 —
     * 초과분은 순수 추가 수요이지 소진이 아니다.
     */
    public void consume(BigDecimal confirmedOrderQty) {
        if (confirmedOrderQty == null || confirmedOrderQty.signum() <= 0) {
            return;
        }
        this.consumedQty = consumedQty.add(confirmedOrderQty).min(targetQty);
    }

    /** 아직 소진되지 않은 예측량. 총수요 계산의 입력이다. */
    public BigDecimal unconsumedForecast() {
        BigDecimal remaining = targetQty.subtract(consumedQty);
        return remaining.signum() < 0 ? BigDecimal.ZERO : remaining;
    }

    private static void validateTargetQty(BigDecimal targetQty) {
        if (targetQty == null || targetQty.signum() <= 0) {
            throw new BusinessException(ErrorCode.ERR_DM_007)
                    .onField("targetQty")
                    .with("targetQty", String.valueOf(targetQty));
        }
    }

    private static void validateNotPast(YearMonth yearMonth, YearMonth currentMonth) {
        if (currentMonth != null && yearMonth.isBefore(currentMonth)) {
            throw new BusinessException(ErrorCode.ERR_DM_009)
                    .onField("yearMonth")
                    .with("yearMonth", yearMonth.toString())
                    .with("currentMonth", currentMonth.toString());
        }
    }

    private static void requireId(Long value, String field) {
        if (value == null) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, field + " is required")
                    .onField(field);
        }
    }

    public Long getId() {
        return id;
    }

    public Long getSalesChannelId() {
        return salesChannelId;
    }

    public Long getItemId() {
        return itemId;
    }

    public Long getVariantId() {
        return variantId;
    }

    public YearMonth getYearMonth() {
        return yearMonth;
    }

    public BigDecimal getTargetQty() {
        return targetQty;
    }

    public BigDecimal getConsumedQty() {
        return consumedQty;
    }

    public DemandPlanStatus getStatus() {
        return status;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public Long getVersion() {
        return version;
    }
}
