package com.madp.domain.scm.domain.entity;

import com.madp.common.jpa.BaseTimeEntity;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 재고 — 품목·창고 단위의 현재고.
 *
 * <p><b>MRP 순소요량의 입력이다.</b> 품목의 첫 소요일은 이 값에서 출발하고, 이후 소요일은
 * 앞에서 쓰고 남은 예상 가용재고를 넘겨받는다({@code MrpEngine}). 결과 행의 {@code on_hand}에는
 * 모든 소요일에 이 값이 그대로 남아 위험도의 안전재고 판정에 쓰인다.
 *
 * <p><b>현재고가 음수가 되면 계산으로 메울 수 없다.</b> 데이터 오류이므로 조정 단계에서
 * ERR_SC_041로 막는다. MRP가 음수 재고를 만나면 배치를 중단한다 — 음수를 0으로
 * 취급하면 실제로 없는 재고가 있는 것처럼 계산된다.
 *
 * <p>복합 PK({@code itemId} + {@code warehouseId})다. 조합당 한 행이므로 대리 키가 없다.
 */
@Entity
@Table(name = "inventory", schema = "scm_db")
public class Inventory extends BaseTimeEntity {

    @EmbeddedId
    private InventoryKey id;

    @Column(name = "on_hand_qty", nullable = false, precision = 15, scale = 3)
    private BigDecimal onHandQty = BigDecimal.ZERO;

    /** 이미 다른 계획에 묶인 수량. 가용 재고 = 현재고 − 할당. */
    @Column(name = "allocated_qty", nullable = false, precision = 15, scale = 3)
    private BigDecimal allocatedQty = BigDecimal.ZERO;

    /** 발주 확정되어 들어올 예정인 수량. 입고예정과 별개로 집계된다. */
    @Column(name = "on_order_qty", nullable = false, precision = 15, scale = 3)
    private BigDecimal onOrderQty = BigDecimal.ZERO;

    @Column(name = "as_of_date")
    private LocalDate asOfDate;

    protected Inventory() {
    }

    private Inventory(InventoryKey id, BigDecimal onHandQty, LocalDate asOfDate) {
        this.id = id;
        this.onHandQty = onHandQty;
        this.asOfDate = asOfDate;
    }

    public static Inventory create(Long itemId, Long warehouseId,
                                   BigDecimal onHandQty, LocalDate asOfDate) {
        Objects.requireNonNull(itemId, "itemId must not be null");
        Objects.requireNonNull(warehouseId, "warehouseId must not be null");

        BigDecimal quantity = onHandQty == null ? BigDecimal.ZERO : onHandQty;
        requireNonNegative(itemId, quantity);

        return new Inventory(new InventoryKey(itemId, warehouseId), quantity, asOfDate);
    }

    /**
     * 수동 조정. 음수를 넘기면 감소다.
     *
     * @throws BusinessException 조정 수량 0 (ERR_SC_042), 결과가 음수 (ERR_SC_041)
     */
    public void adjust(BigDecimal adjustQty, LocalDate asOfDate) {
        if (adjustQty == null || adjustQty.signum() == 0) {
            throw new BusinessException(ErrorCode.ERR_SC_042).onField("adjustQty");
        }
        BigDecimal adjusted = onHandQty.add(adjustQty);
        requireNonNegative(id.getItemId(), adjusted);

        this.onHandQty = adjusted;
        this.asOfDate = asOfDate;
    }

    /** 계획에 묶는다. 가용 재고를 넘겨 할당할 수는 없다. */
    public void allocate(BigDecimal qty) {
        if (qty == null || qty.signum() <= 0) {
            return;
        }
        BigDecimal newAllocated = allocatedQty.add(qty);
        if (newAllocated.compareTo(onHandQty) > 0) {
            throw new BusinessException(ErrorCode.ERR_SC_041)
                    .onField("allocatedQty")
                    .with("onHandQty", onHandQty.toPlainString())
                    .with("requestedAllocation", newAllocated.toPlainString());
        }
        this.allocatedQty = newAllocated;
    }

    public void changeOnOrderQty(BigDecimal onOrderQty) {
        this.onOrderQty = onOrderQty == null ? BigDecimal.ZERO : onOrderQty;
    }

    /**
     * 가용 재고 = 현재고 − 할당.
     *
     * <p>MRP가 순소요량을 낼 때 쓰는 값은 이쪽이 맞다. 이미 다른 계획에 묶인 재고를
     * 다시 쓸 수 있다고 보면 같은 물량을 두 번 배정하게 된다.
     */
    public BigDecimal availableQty() {
        BigDecimal available = onHandQty.subtract(allocatedQty);
        return available.signum() < 0 ? BigDecimal.ZERO : available;
    }

    /** 안전재고 미달인지. 위험도 HIGH 판정의 근거 중 하나다. */
    public boolean isBelowSafetyStock(BigDecimal safetyStock) {
        return safetyStock != null && availableQty().compareTo(safetyStock) < 0;
    }

    private static void requireNonNegative(Long itemId, BigDecimal quantity) {
        if (quantity.signum() < 0) {
            throw new BusinessException(ErrorCode.ERR_SC_041)
                    .onField("onHandQty")
                    .with("itemId", itemId)
                    .with("onHandQty", quantity.toPlainString());
        }
    }

    public Long getItemId() {
        return id.getItemId();
    }

    public Long getWarehouseId() {
        return id.getWarehouseId();
    }

    public BigDecimal getOnHandQty() {
        return onHandQty;
    }

    public BigDecimal getAllocatedQty() {
        return allocatedQty;
    }

    public BigDecimal getOnOrderQty() {
        return onOrderQty;
    }

    public LocalDate getAsOfDate() {
        return asOfDate;
    }

    /** 복합 PK. */
    @Embeddable
    public static class InventoryKey implements Serializable {

        @Column(name = "item_id", nullable = false)
        private Long itemId;

        @Column(name = "warehouse_id", nullable = false)
        private Long warehouseId;

        protected InventoryKey() {
        }

        public InventoryKey(Long itemId, Long warehouseId) {
            this.itemId = itemId;
            this.warehouseId = warehouseId;
        }

        public Long getItemId() {
            return itemId;
        }

        public Long getWarehouseId() {
            return warehouseId;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof InventoryKey other)) {
                return false;
            }
            return Objects.equals(itemId, other.itemId)
                    && Objects.equals(warehouseId, other.warehouseId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(itemId, warehouseId);
        }

        @Override
        public String toString() {
            return itemId + "@" + warehouseId;
        }
    }
}
