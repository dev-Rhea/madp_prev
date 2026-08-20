package com.madp.domain.scm.api.dto;

import com.madp.domain.scm.domain.entity.Inventory;
import com.madp.domain.scm.domain.entity.ItemLlc;
import com.madp.domain.scm.domain.entity.ReceiptSourceType;
import com.madp.domain.scm.domain.entity.ScheduledReceipt;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** 재고 · 입고예정 · LLC 요청·응답. */
public final class ScmDtos {

    private ScmDtos() {
    }

    /**
     * @param availableQty 가용 재고 = 현재고 − 할당. MRP가 실제로 쓰는 값이라 함께 노출한다
     */
    public record InventoryResponse(
            Long itemId,
            Long warehouseId,
            BigDecimal onHandQty,
            BigDecimal allocatedQty,
            BigDecimal onOrderQty,
            BigDecimal availableQty,
            LocalDate asOfDate) {

        public static InventoryResponse from(Inventory inventory) {
            return new InventoryResponse(
                    inventory.getItemId(), inventory.getWarehouseId(),
                    inventory.getOnHandQty(), inventory.getAllocatedQty(),
                    inventory.getOnOrderQty(), inventory.availableQty(),
                    inventory.getAsOfDate());
        }
    }

    public record ScheduledReceiptRequest(
            @NotNull Long itemId,
            @NotNull @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate expectedDate,
            @NotNull @Positive BigDecimal qty,
            @NotNull ReceiptSourceType sourceType,
            @Size(max = 50) String sourceRef) {
    }

    public record ScheduledReceiptResponse(
            Long receiptId,
            Long itemId,
            LocalDate expectedDate,
            BigDecimal qty,
            ReceiptSourceType sourceType,
            String sourceRef) {

        public static ScheduledReceiptResponse from(ScheduledReceipt receipt) {
            return new ScheduledReceiptResponse(
                    receipt.getId(), receipt.getItemId(), receipt.getExpectedDate(),
                    receipt.getQty(), receipt.getSourceType(), receipt.getSourceRef());
        }
    }

    public record ItemLlcResponse(
            Long itemId,
            int lowLevelCode,
            boolean dirty,
            Instant calculatedAt) {

        public static ItemLlcResponse from(ItemLlc llc) {
            return new ItemLlcResponse(llc.getItemId(), llc.getLowLevelCode(),
                    llc.isDirty(), llc.getCalculatedAt());
        }
    }
}
