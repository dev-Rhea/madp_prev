package com.madp.domain.scm.domain.service;

import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.domain.scm.domain.service.lotsizing.FixedOrderQtyStrategy;
import com.madp.domain.scm.domain.service.lotsizing.LotForLotStrategy;
import com.madp.domain.scm.domain.service.lotsizing.LotSizingStrategies;
import com.madp.domain.scm.domain.service.lotsizing.PeriodOrderQtyStrategy;
import com.madp.domain.scm.domain.vo.ItemSupplyPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 「날짜·수량 계산 규칙」 6장(Lot Sizing 정의)과 10장 LotSizingTest 표를 고정한다.
 */
@DisplayName("계획 발주 수량 — Lot Sizing · MOQ · 배수 · 정수 보정")
class PlannedOrderQuantityCalculatorTest {

    private final PlannedOrderQuantityCalculator calculator = new PlannedOrderQuantityCalculator();

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    @Nested
    @DisplayName("규칙 문서 기대값 표")
    class DocumentedCases {

        @Test
        @DisplayName("L4L — netReq 1234.5 → 1234.5")
        void lotForLot() {
            ItemSupplyPolicy item = ItemSupplyPolicy.lotForLot(1L, "L");

            assertThat(calculator.plannedOrderQty(bd("1234.5"), item))
                    .isEqualByComparingTo("1234.5");
        }

        @Test
        @DisplayName("FOQ — netReq 1200, lotSize 500 → 1500")
        void fixedOrderQty() {
            ItemSupplyPolicy item = ItemSupplyPolicy.fixedOrderQty(1L, "L", bd("500"));

            assertThat(calculator.plannedOrderQty(bd("1200"), item))
                    .isEqualByComparingTo("1500");
        }

        @Test
        @DisplayName("FOQ 정확히 나눠떨어짐 — netReq 1000, lotSize 500 → 1000")
        void fixedOrderQtyExact() {
            ItemSupplyPolicy item = ItemSupplyPolicy.fixedOrderQty(1L, "L", bd("500"));

            assertThat(calculator.plannedOrderQty(bd("1000"), item))
                    .isEqualByComparingTo("1000");
        }

        @Test
        @DisplayName("MOQ 적용 — netReq 50, moq 100 → 100")
        void minimumOrderQty() {
            ItemSupplyPolicy item = ItemSupplyPolicy.lotForLot(1L, "L")
                    .withMinimumOrderQty(bd("100"));

            assertThat(calculator.plannedOrderQty(bd("50"), item))
                    .isEqualByComparingTo("100");
        }

        @Test
        @DisplayName("배수 반올림 — netReq 105, rounding 25 → 125")
        void roundingValue() {
            ItemSupplyPolicy item = ItemSupplyPolicy.lotForLot(1L, "L")
                    .withRoundingValue(bd("25"));

            assertThat(calculator.plannedOrderQty(bd("105"), item))
                    .isEqualByComparingTo("125");
        }

        @Test
        @DisplayName("EA 정수 보정 — netReq 12.4, unit EA → 13")
        void discreteUnit() {
            ItemSupplyPolicy item = ItemSupplyPolicy.lotForLot(1L, "EA");

            assertThat(calculator.plannedOrderQty(bd("12.4"), item))
                    .isEqualByComparingTo("13");
        }

        @Test
        @DisplayName("복합 — netReq 105.3, moq 100, rounding 25, EA → 125")
        void combined() {
            ItemSupplyPolicy item = ItemSupplyPolicy.lotForLot(1L, "EA")
                    .withMinimumOrderQty(bd("100"))
                    .withRoundingValue(bd("25"));

            assertThat(calculator.plannedOrderQty(bd("105.3"), item))
                    .isEqualByComparingTo("125");
        }
    }

    @Nested
    @DisplayName("적용 순서 — MOQ가 배수 반올림보다 먼저")
    class ApplicationOrder {

        @Test
        @DisplayName("MOQ를 먼저 적용해야 배수 조건이 최종적으로 지켜진다")
        void moqBeforeRounding() {
            // netReq 30, moq 100, rounding 40
            //   ⭕ MOQ 먼저: max(30,100)=100 → ceil(100/40)=3 → 120  (배수 ⭕, MOQ ⭕)
            //   ❌ 배수 먼저: ceil(30/40)=1 → 40 → max(40,100)=100   (MOQ ⭕, 배수 ❌ 100은 40의 배수 아님)
            ItemSupplyPolicy item = ItemSupplyPolicy.lotForLot(1L, "L")
                    .withMinimumOrderQty(bd("100"))
                    .withRoundingValue(bd("40"));

            BigDecimal result = calculator.plannedOrderQty(bd("30"), item);

            assertThat(result).isEqualByComparingTo("120");
            assertThat(result.remainder(bd("40")))
                    .as("최종 결과는 배수 조건을 만족해야 한다")
                    .isEqualByComparingTo("0");
            assertThat(result).isGreaterThanOrEqualTo(bd("100"));
        }

        @Test
        @DisplayName("FOQ 결과에도 MOQ와 배수가 이어서 적용된다")
        void chainedOnTopOfFoq() {
            // FOQ: ceil(120/500)=1 → 500 → moq 800 → 800 → rounding 300 → ceil(800/300)=3 → 900
            ItemSupplyPolicy item = ItemSupplyPolicy.fixedOrderQty(1L, "L", bd("500"))
                    .withMinimumOrderQty(bd("800"))
                    .withRoundingValue(bd("300"));

            assertThat(calculator.plannedOrderQty(bd("120"), item))
                    .isEqualByComparingTo("900");
        }

        @Test
        @DisplayName("정수 보정은 배수 반올림 다음이다")
        void discreteAfterRounding() {
            // rounding 2.5 → ceil(10.1/2.5)=5 → 12.5 → EA → ceil → 13
            ItemSupplyPolicy item = ItemSupplyPolicy.lotForLot(1L, "EA")
                    .withRoundingValue(bd("2.5"));

            assertThat(calculator.plannedOrderQty(bd("10.1"), item))
                    .isEqualByComparingTo("13");
        }
    }

    @Nested
    @DisplayName("올림 방향")
    class RoundingDirection {

        @Test
        @DisplayName("정수 보정은 항상 올린다 — 12.1도 13")
        void alwaysCeilingForDiscrete() {
            ItemSupplyPolicy item = ItemSupplyPolicy.lotForLot(1L, "EA");

            assertThat(calculator.plannedOrderQty(bd("12.1"), item)).isEqualByComparingTo("13");
            assertThat(calculator.plannedOrderQty(bd("12.9"), item)).isEqualByComparingTo("13");
            assertThat(calculator.plannedOrderQty(bd("13.0"), item)).isEqualByComparingTo("13");
        }

        @Test
        @DisplayName("연속 단위는 정수로 올리지 않는다")
        void continuousUnitKeepsFraction() {
            ItemSupplyPolicy item = ItemSupplyPolicy.lotForLot(1L, "KG");

            assertThat(calculator.plannedOrderQty(bd("12.4"), item)).isEqualByComparingTo("12.4");
        }

        @Test
        @DisplayName("단위가 없으면 연속 단위로 본다")
        void nullUnitIsContinuous() {
            ItemSupplyPolicy item = ItemSupplyPolicy.lotForLot(1L, null);

            assertThat(calculator.plannedOrderQty(bd("12.4"), item)).isEqualByComparingTo("12.4");
        }

        @Test
        @DisplayName("단위 대소문자는 구분하지 않는다")
        void unitIsCaseInsensitive() {
            ItemSupplyPolicy item = ItemSupplyPolicy.lotForLot(1L, "ea");

            assertThat(calculator.plannedOrderQty(bd("12.4"), item)).isEqualByComparingTo("13");
        }
    }

    @Nested
    @DisplayName("저장 정밀도")
    class Storage {

        @Test
        @DisplayName("결과는 저장 scale 3으로 맞춘다")
        void appliesStorageScale() {
            ItemSupplyPolicy item = ItemSupplyPolicy.lotForLot(1L, "L");

            assertThat(calculator.plannedOrderQty(bd("1234.5"), item).scale()).isEqualTo(3);
        }

        @Test
        @DisplayName("scale 6 소수는 저장 시 HALF_UP으로 접힌다")
        void halfUpOnStore() {
            ItemSupplyPolicy item = ItemSupplyPolicy.lotForLot(1L, "L");

            assertThat(calculator.plannedOrderQty(bd("10.123456"), item))
                    .isEqualByComparingTo("10.123");
            assertThat(calculator.plannedOrderQty(bd("10.123556"), item))
                    .isEqualByComparingTo("10.124");
        }
    }

    @Nested
    @DisplayName("경계 · 오류")
    class Guards {

        @Test
        @DisplayName("순소요 0이면 0을 반환한다")
        void zeroNetRequirement() {
            ItemSupplyPolicy item = ItemSupplyPolicy.fixedOrderQty(1L, "EA", bd("500"))
                    .withMinimumOrderQty(bd("100"));

            assertThat(calculator.plannedOrderQty(BigDecimal.ZERO, item))
                    .as("소요가 없으면 MOQ도 적용하지 않는다")
                    .isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("순소요가 음수면 계약 위반")
        void rejectsNegativeNetRequirement() {
            assertThatThrownBy(() -> calculator.plannedOrderQty(
                    bd("-1"), ItemSupplyPolicy.lotForLot(1L, "EA")))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("FOQ인데 lotSize가 없으면 ERR_SC_005")
        void foqWithoutLotSize() {
            ItemSupplyPolicy item = new ItemSupplyPolicy(
                    7L, LotSizingPolicy.FOQ, null, null, null, "EA");

            assertThatThrownBy(() -> calculator.plannedOrderQty(bd("100"), item))
                    .isInstanceOf(SupplyCalculationException.class)
                    .satisfies(e -> assertThat(((SupplyCalculationException) e).errorCode())
                            .isEqualTo("ERR_SC_005"));
        }

        @Test
        @DisplayName("lotSize가 0 이하여도 ERR_SC_005")
        void foqWithNonPositiveLotSize() {
            ItemSupplyPolicy item = ItemSupplyPolicy.fixedOrderQty(1L, "EA", BigDecimal.ZERO);

            assertThatThrownBy(() -> calculator.plannedOrderQty(bd("100"), item))
                    .isInstanceOf(SupplyCalculationException.class);
        }

        @Test
        @DisplayName("POQ는 8월 범위 밖이므로 조용히 틀리는 대신 즉시 실패한다")
        void poqNotImplemented() {
            ItemSupplyPolicy item = new ItemSupplyPolicy(
                    1L, LotSizingPolicy.POQ, null, null, null, "EA");

            assertThatThrownBy(() -> calculator.plannedOrderQty(bd("100"), item))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThat(LotSizingPolicy.POQ.isImplemented()).isFalse();
            assertThat(LotSizingPolicy.L4L.isImplemented()).isTrue();
            assertThat(LotSizingPolicy.FOQ.isImplemented()).isTrue();
        }

        @Test
        @DisplayName("등록되지 않은 정책을 만나면 설정 오류로 실패한다")
        void unregisteredPolicy() {
            PlannedOrderQuantityCalculator partial = new PlannedOrderQuantityCalculator(
                    MrpQuantityPolicy.defaults(),
                    LotSizingStrategies.of(new LotForLotStrategy()));
            ItemSupplyPolicy item = ItemSupplyPolicy.fixedOrderQty(1L, "EA", bd("500"));

            assertThatThrownBy(() -> partial.plannedOrderQty(bd("100"), item))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("같은 정책을 두 번 등록하면 구성 시점에 실패한다")
        void rejectsDuplicateStrategy() {
            assertThatThrownBy(() -> LotSizingStrategies.of(
                    new LotForLotStrategy(), new LotForLotStrategy()))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("기본 구성은 L4L · FOQ · POQ를 모두 들고 있다")
        void defaultsRegisterAllPolicies() {
            LotSizingStrategies defaults = LotSizingStrategies.defaults();

            assertThat(defaults.get(LotSizingPolicy.L4L)).isInstanceOf(LotForLotStrategy.class);
            assertThat(defaults.get(LotSizingPolicy.FOQ)).isInstanceOf(FixedOrderQtyStrategy.class);
            assertThat(defaults.get(LotSizingPolicy.POQ)).isInstanceOf(PeriodOrderQtyStrategy.class);
        }
    }
}
