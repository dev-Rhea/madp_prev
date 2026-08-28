package com.madp.domain.scm.domain.entity;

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

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 입고예정 — 이미 확정되어 들어올 물량.
 *
 * <p><b>순소요량에서 차감된다.</b> 들어올 게 확정된 물량을 빼지 않으면 같은 자재를
 * 두 번 발주하게 된다.
 *
 * <p><b>8월에는 수동 등록이다.</b> 구매 모듈(PR/PO)이 9월이라, 데모에서는 이 API로
 * MRP 입력을 채운다.
 *
 * <p>{@code expectedDate}는 Plant 로컬 날짜다. 소요일과 비교되므로 {@code LocalDate}여야 한다.
 */
@Entity
@Table(
        name = "scheduled_receipt",
        schema = "scm_db",
        indexes = {
                @Index(name = "idx_sr_item_date", columnList = "item_id, expected_date"),
                /*
                 * 품목을 가리지 않고 날짜로만 훑는 경로. MRP가 조립 단계에서
                 * findAllArrivingBefore(마지막 소요일)로 한 번에 읽는다.
                 * 위 인덱스는 선두가 item_id라 이 스캔에 쓰이지 않는다.
                 */
                @Index(name = "idx_sr_date", columnList = "expected_date")
        })
public class ScheduledReceipt extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "receipt_id")
    private Long id;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Column(name = "expected_date", nullable = false)
    private LocalDate expectedDate;

    @Column(name = "qty", nullable = false, precision = 15, scale = 3)
    private BigDecimal qty;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 10)
    private ReceiptSourceType sourceType;

    /** 발주번호·오더번호 등 외부 참조. 스키마 간 FK는 걸지 않는다. */
    @Column(name = "source_ref", length = 50)
    private String sourceRef;

    protected ScheduledReceipt() {
    }

    private ScheduledReceipt(Long itemId, LocalDate expectedDate, BigDecimal qty,
                             ReceiptSourceType sourceType, String sourceRef) {
        this.itemId = itemId;
        this.expectedDate = expectedDate;
        this.qty = qty;
        this.sourceType = sourceType;
        this.sourceRef = sourceRef;
    }

    /**
     * @throws BusinessException 필수값 누락, 수량 0 이하
     */
    public static ScheduledReceipt create(Long itemId, LocalDate expectedDate, BigDecimal qty,
                                          ReceiptSourceType sourceType, String sourceRef) {
        if (itemId == null) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, "itemId is required")
                    .onField("itemId");
        }
        if (expectedDate == null) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, "expectedDate is required")
                    .onField("expectedDate");
        }
        if (sourceType == null) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, "sourceType is required")
                    .onField("sourceType");
        }
        if (qty == null || qty.signum() <= 0) {
            throw new BusinessException(ErrorCode.ERR_SC_042, "qty must be positive")
                    .onField("qty");
        }
        return new ScheduledReceipt(itemId, expectedDate, qty, sourceType, sourceRef);
    }

    /**
     * 소요일까지 도착하는지.
     *
     * <p>소요일 <b>당일</b> 도착은 늦다. require_date는 "그날 시작 시점에 자재가 있어야
     * 한다"는 뜻이므로 전날까지 입고되어야 한다.
     */
    public boolean arrivesBefore(LocalDate requireDate) {
        return expectedDate.isBefore(requireDate);
    }

    public Long getId() {
        return id;
    }

    public Long getItemId() {
        return itemId;
    }

    public LocalDate getExpectedDate() {
        return expectedDate;
    }

    public BigDecimal getQty() {
        return qty;
    }

    public ReceiptSourceType getSourceType() {
        return sourceType;
    }

    public String getSourceRef() {
        return sourceRef;
    }
}
