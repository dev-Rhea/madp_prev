package com.madp.domain.production.domain.entity;

import com.madp.common.jpa.BaseTimeEntity;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.domain.production.domain.vo.SequenceCandidate;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 생산순서 한 건 — 라인·일자 안에서 무엇을 몇 번째로 만들 것인가.
 *
 * <h2>순번은 간격 채번이다</h2>
 * 1000, 2000, 3000… 으로 매긴다. Drag&amp;Drop으로 한 건을 옮길 때 <b>인접 두 항목의
 * 중간값 하나만 UPDATE</b>하면 되므로 전체 재정렬이 필요 없다. 연속 번호였다면 한 건을
 * 옮기려고 뒤쪽 전부를 다시 매겨야 하고, 그 사이 다른 사용자의 수정과 겹쳐 충돌이
 * 무더기로 난다.
 *
 * <h2>낙관적 락을 거는 이유</h2>
 * 순서 조정은 <b>계획자 여러 명이 같은 화면을 보며</b> 하는 작업이다. 두 사람이 같은
 * 오더를 서로 다른 자리로 옮기면 나중 저장이 앞선 것을 소리 없이 덮는다. {@code @Version}이
 * 그 순간을 409로 만들고, 응답에 서버의 현재 버전을 실어 클라이언트가 재조회 없이
 * 충돌 지점을 알 수 있게 한다.
 *
 * <p>비관적 락을 쓰지 않는 이유는 조정이 드물고 짧기 때문이다. 화면을 여는 동안 행을
 * 잠그면 다른 계획자가 아무것도 못 한다.
 */
@Entity
@Table(
        name = "production_order",
        schema = "production_db",
        indexes = {
                /*
                 * 조회의 주 경로이자 커서 페이징 축.
                 * (line_id, plan_date)로 좁히고 sequence_no로 순서대로 읽는다.
                 */
                @Index(name = "idx_po_line_date_seq",
                        columnList = "line_id, plan_date, sequence_no"),
                @Index(name = "idx_po_plan", columnList = "production_plan_id"),
                @Index(name = "idx_po_plant_date", columnList = "plant_id, plan_date, status")
        })
public class ProductionOrder extends BaseTimeEntity {

    // 하루 480대 × 라인 수를 bulk insert한다. IDENTITY는 배치를 막으므로 시퀀스다
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "production_order_seq_gen")
    @SequenceGenerator(name = "production_order_seq_gen",
            sequenceName = "production_order_seq",
            schema = "production_db", allocationSize = 500)
    @Column(name = "production_order_id")
    private Long id;

    @Column(name = "production_plan_id", nullable = false)
    private Long productionPlanId;

    @Column(name = "plant_id", nullable = false)
    private Long plantId;

    @Column(name = "line_id", nullable = false)
    private Long lineId;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Column(name = "variant_id")
    private Long variantId;

    @Column(name = "plan_date", nullable = false)
    private LocalDate planDate;

    @Column(name = "qty", nullable = false, precision = 15, scale = 3)
    private BigDecimal qty;

    /** 1000, 2000, 3000… 라인·일자 안에서 유일하다. */
    @Column(name = "sequence_no", nullable = false)
    private Long sequenceNo;

    /** 셋업 전환 판정 키. 인접한 두 오더의 값이 다르면 전환이 일어난다. */
    @Column(name = "setup_group", length = 50)
    private String setupGroup;

    /** 9월 Spacing 제약 판정용. 8월에는 저장만 한다. */
    @Column(name = "option_code", length = 50)
    private String optionCode;

    @Column(name = "planned_start")
    private LocalDateTime plannedStart;

    @Column(name = "planned_end")
    private LocalDateTime plannedEnd;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ProductionOrderStatus status;

    /**
     * 낙관적 락.
     *
     * <p>순서 조정이 서로를 덮어쓰는 것을 막는다. 9월에는 이 값이 이벤트 stale 판정
     * 기준으로 그대로 쓰인다 — 나중에 추가하면 전량 재동기화가 필요하다.
     */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected ProductionOrder() {
    }

    private ProductionOrder(Long productionPlanId, Long plantId, Long lineId, Long itemId,
                            Long variantId, LocalDate planDate, BigDecimal qty,
                            Long sequenceNo, String setupGroup, String optionCode) {
        this.productionPlanId = productionPlanId;
        this.plantId = plantId;
        this.lineId = lineId;
        this.itemId = itemId;
        this.variantId = variantId;
        this.planDate = planDate;
        this.qty = qty;
        this.sequenceNo = sequenceNo;
        this.setupGroup = setupGroup;
        this.optionCode = optionCode;
        this.status = ProductionOrderStatus.PLANNED;
    }

    /** 순서 결정 결과 한 건을 오더로 만든다. */
    public static ProductionOrder of(SequenceCandidate candidate, long plantId, long lineId,
                                     LocalDate planDate, long sequenceNo) {
        return new ProductionOrder(
                candidate.productionPlanId(), plantId, lineId, candidate.itemId(),
                candidate.variantId(), planDate, candidate.qty(), sequenceNo,
                candidate.setupGroup(), candidate.optionCode());
    }

    /**
     * 순번 변경.
     *
     * <p><b>진행 중인 오더는 옮길 수 없다.</b> 이미 라인에 올라간 것을 뒤로 미루는 것은
     * 계획이 아니라 사실과 다른 기록을 만드는 일이다.
     *
     * @throws BusinessException 진행 중 (ERR_PP_022)
     */
    public void resequence(long newSequenceNo) {
        if (status == ProductionOrderStatus.IN_PROGRESS) {
            throw new BusinessException(ErrorCode.ERR_PP_022)
                    .with("productionOrderId", id)
                    .with("status", status.name());
        }
        if (newSequenceNo <= 0) {
            throw new IllegalArgumentException(
                    "sequenceNo must be positive: " + newSequenceNo);
        }
        this.sequenceNo = newSequenceNo;
    }

    /**
     * 상태 전이.
     *
     * @throws BusinessException 유효하지 않은 전이 (ERR_PP_021)
     */
    public void changeStatus(ProductionOrderStatus next) {
        if (!status.canTransitionTo(next)) {
            throw new BusinessException(ErrorCode.ERR_PP_021)
                    .with("productionOrderId", id)
                    .with("from", status.name())
                    .with("to", next.name());
        }
        this.status = next;
    }

    /** 이 오더와 다음 오더 사이에 셋업 전환이 있는가. */
    public boolean setupChangesTo(ProductionOrder next) {
        return next != null && setupGroup != null && !setupGroup.equals(next.setupGroup);
    }

    public Long getId() {
        return id;
    }

    public Long getProductionPlanId() {
        return productionPlanId;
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

    public LocalDate getPlanDate() {
        return planDate;
    }

    public BigDecimal getQty() {
        return qty;
    }

    public Long getSequenceNo() {
        return sequenceNo;
    }

    public String getSetupGroup() {
        return setupGroup;
    }

    public String getOptionCode() {
        return optionCode;
    }

    public LocalDateTime getPlannedStart() {
        return plannedStart;
    }

    public LocalDateTime getPlannedEnd() {
        return plannedEnd;
    }

    public ProductionOrderStatus getStatus() {
        return status;
    }

    public Long getVersion() {
        return version;
    }
}
