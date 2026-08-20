package com.madp.domain.scm.domain.entity;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("재고 · 입고예정 · LLC 엔티티")
class InventoryTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 9, 1);
    private static final LocalDate SEP_15 = LocalDate.of(2026, 9, 15);
    private static final Instant NOW = Instant.parse("2026-08-20T01:00:00Z");

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static Inventory inventory(String onHand) {
        return Inventory.create(100L, 1L, bd(onHand), TODAY);
    }

    @Nested
    @DisplayName("Inventory")
    class Inventories {

        @Test
        @DisplayName("기본 생성")
        void create() {
            Inventory inv = inventory("500");

            assertThat(inv.getItemId()).isEqualTo(100L);
            assertThat(inv.getWarehouseId()).isEqualTo(1L);
            assertThat(inv.getOnHandQty()).isEqualByComparingTo("500");
            assertThat(inv.getAllocatedQty()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("현재고가 음수면 ERR_SC_041 — 계산으로 메울 수 없는 데이터 오류다")
        void rejectsNegativeOnHand() {
            assertThatThrownBy(() -> Inventory.create(100L, 1L, bd("-1"), TODAY))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).errorCode())
                            .isEqualTo(ErrorCode.ERR_SC_041));
        }

        @Test
        @DisplayName("가용 재고 = 현재고 − 할당")
        void availableQty() {
            Inventory inv = inventory("500");
            inv.allocate(bd("120"));

            assertThat(inv.availableQty())
                    .as("이미 다른 계획에 묶인 재고를 다시 쓰면 같은 물량을 두 번 배정한다")
                    .isEqualByComparingTo("380");
        }

        @Test
        @DisplayName("가용 재고를 넘겨 할당할 수 없다")
        void allocationCappedByOnHand() {
            Inventory inv = inventory("500");

            assertThatThrownBy(() -> inv.allocate(bd("501")))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).errorCode())
                            .isEqualTo(ErrorCode.ERR_SC_041));
        }

        @Test
        @DisplayName("조정으로 증감한다")
        void adjust() {
            Inventory inv = inventory("500");

            inv.adjust(bd("100"), TODAY);
            assertThat(inv.getOnHandQty()).isEqualByComparingTo("600");

            inv.adjust(bd("-250"), TODAY);
            assertThat(inv.getOnHandQty()).isEqualByComparingTo("350");
        }

        @Test
        @DisplayName("조정 결과가 음수면 ERR_SC_041")
        void adjustCannotGoNegative() {
            Inventory inv = inventory("100");

            assertThatThrownBy(() -> inv.adjust(bd("-101"), TODAY))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).errorCode())
                            .isEqualTo(ErrorCode.ERR_SC_041));
        }

        @Test
        @DisplayName("조정 수량이 0이면 ERR_SC_042")
        void rejectsZeroAdjust() {
            Inventory inv = inventory("100");

            assertThatThrownBy(() -> inv.adjust(BigDecimal.ZERO, TODAY))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).errorCode())
                            .isEqualTo(ErrorCode.ERR_SC_042));
            assertThatThrownBy(() -> inv.adjust(null, TODAY))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("안전재고 미달 판정은 가용 재고 기준이다")
        void belowSafetyStock() {
            Inventory inv = inventory("500");
            inv.allocate(bd("400"));

            assertThat(inv.availableQty()).isEqualByComparingTo("100");
            assertThat(inv.isBelowSafetyStock(bd("150")))
                    .as("현재고 500은 넉넉해 보이지만 실제 쓸 수 있는 건 100이다")
                    .isTrue();
            assertThat(inv.isBelowSafetyStock(bd("50"))).isFalse();
            assertThat(inv.isBelowSafetyStock(null)).isFalse();
        }

        @Test
        @DisplayName("복합 키 동등성")
        void keyEquality() {
            Inventory.InventoryKey a = new Inventory.InventoryKey(100L, 1L);
            Inventory.InventoryKey b = new Inventory.InventoryKey(100L, 1L);
            Inventory.InventoryKey c = new Inventory.InventoryKey(100L, 2L);

            assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);
            assertThat(a).isNotEqualTo(c);
        }
    }

    @Nested
    @DisplayName("ScheduledReceipt")
    class ScheduledReceipts {

        private static ScheduledReceipt receipt(LocalDate expectedDate) {
            return ScheduledReceipt.create(
                    100L, expectedDate, new BigDecimal("2000"), ReceiptSourceType.PO, "PO-001");
        }

        @Test
        @DisplayName("기본 생성")
        void create() {
            ScheduledReceipt r = receipt(SEP_15);

            assertThat(r.getItemId()).isEqualTo(100L);
            assertThat(r.getQty()).isEqualByComparingTo("2000");
            assertThat(r.getSourceType()).isEqualTo(ReceiptSourceType.PO);
        }

        @Test
        @DisplayName("소요일 당일 도착은 늦다 — 전날까지 들어와야 한다")
        void sameDayArrivalIsLate() {
            assertThat(receipt(SEP_15).arrivesBefore(SEP_15))
                    .as("require_date는 그날 시작 시점에 자재가 있어야 한다는 뜻이다")
                    .isFalse();
            assertThat(receipt(SEP_15.minusDays(1)).arrivesBefore(SEP_15)).isTrue();
        }

        @Test
        @DisplayName("수량이 0 이하면 거부한다")
        void rejectsNonPositiveQty() {
            assertThatThrownBy(() -> ScheduledReceipt.create(
                    100L, SEP_15, BigDecimal.ZERO, ReceiptSourceType.PO, null))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("필수값이 없으면 거부한다")
        void requiresKeyFields() {
            assertThatThrownBy(() -> ScheduledReceipt.create(
                    null, SEP_15, bd("1"), ReceiptSourceType.PO, null))
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> ScheduledReceipt.create(
                    100L, null, bd("1"), ReceiptSourceType.PO, null))
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> ScheduledReceipt.create(
                    100L, SEP_15, bd("1"), null, null))
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Nested
    @DisplayName("ItemLlc")
    class ItemLlcs {

        @Test
        @DisplayName("계산 결과로 생성하면 dirty가 아니다")
        void calculated() {
            ItemLlc llc = ItemLlc.calculated(100L, 2, NOW);

            assertThat(llc.getLowLevelCode()).isEqualTo(2);
            assertThat(llc.isDirty()).isFalse();
            assertThat(llc.getCalculatedAt()).isEqualTo(NOW);
        }

        @Test
        @DisplayName("BOM이 바뀌면 표시만 하고 계산하지 않는다")
        void markDirty() {
            ItemLlc llc = ItemLlc.calculated(100L, 2, NOW);

            llc.markDirty();

            assertThat(llc.isDirty()).isTrue();
            assertThat(llc.getLowLevelCode())
                    .as("값은 그대로 남는다 — 재계산 전까지는 이 값으로 돈다")
                    .isEqualTo(2);
        }

        @Test
        @DisplayName("재계산하면 dirty가 내려간다")
        void refresh() {
            ItemLlc llc = ItemLlc.calculated(100L, 2, NOW);
            llc.markDirty();

            llc.refresh(4, NOW.plusSeconds(60));

            assertThat(llc.getLowLevelCode()).isEqualTo(4);
            assertThat(llc.isDirty()).isFalse();
            assertThat(llc.getCalculatedAt()).isEqualTo(NOW.plusSeconds(60));
        }

        @Test
        @DisplayName("레벨은 음수일 수 없다")
        void rejectsNegativeLevel() {
            assertThatThrownBy(() -> ItemLlc.calculated(100L, -1, NOW))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatCode(() -> ItemLlc.calculated(100L, 0, NOW)).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("품목 ID는 필수")
        void requiresItemId() {
            assertThatThrownBy(() -> ItemLlc.calculated(null, 0, NOW))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
