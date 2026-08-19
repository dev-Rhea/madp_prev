package com.madp.domain.scm.domain.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 「날짜·수량 계산 규칙」 계산 순서 1~4단계와 10장 NetRequirementCalculatorTest 표를 고정한다.
 */
@DisplayName("총소요량 · 순소요량")
class NetRequirementCalculatorTest {

    private final GrossRequirementCalculator gross = new GrossRequirementCalculator();
    private final NetRequirementCalculator net = new NetRequirementCalculator();

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    @Nested
    @DisplayName("1·2단계 — 총소요량과 스크랩")
    class GrossRequirement {

        @Test
        @DisplayName("상위 계획수량 × 단위당 소요량")
        void multipliesParentQty() {
            assertThat(gross.componentRequirement(bd("1000"), bd("1.5"), null))
                    .isEqualByComparingTo("1500");
        }

        @Test
        @DisplayName("스크랩은 가산 — 총소요 1000, scrap 0.02 → 1020")
        void appliesScrapAdditively() {
            assertThat(gross.applyScrap(bd("1000"), bd("0.02")))
                    .isEqualByComparingTo("1020");
        }

        @Test
        @DisplayName("스크랩률이 null이거나 0이면 그대로")
        void noScrap() {
            assertThat(gross.applyScrap(bd("1000"), null)).isEqualByComparingTo("1000");
            assertThat(gross.applyScrap(bd("1000"), BigDecimal.ZERO)).isEqualByComparingTo("1000");
        }

        @Test
        @DisplayName("소수 소요량도 정확히 계산한다 — 도료 0.035L")
        void handlesFractionalQtyPerUnit() {
            assertThat(gross.componentRequirement(bd("1000"), bd("0.035"), null))
                    .isEqualByComparingTo("35");
        }

        @Test
        @DisplayName("중간값은 scale 6을 유지한다")
        void keepsCalculationScale() {
            assertThat(gross.componentRequirement(bd("1000"), bd("1.5"), null).scale())
                    .isEqualTo(6);
        }

        @Test
        @DisplayName("여러 부모의 소요를 합산한다")
        void accumulatesAcrossParents() {
            BigDecimal a = gross.componentRequirement(bd("100"), bd("2"), null);
            BigDecimal b = gross.componentRequirement(bd("50"), bd("3"), null);

            assertThat(gross.accumulate(List.of(a, b))).isEqualByComparingTo("350");
        }

        @Test
        @DisplayName("합산 대상이 없으면 0")
        void accumulatesEmpty() {
            assertThat(gross.accumulate(List.of())).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("소요량이 0 이하면 ERR_SC_023")
        void rejectsNonPositiveQtyPerUnit() {
            assertThatThrownBy(() -> gross.componentRequirement(bd("100"), BigDecimal.ZERO, null))
                    .isInstanceOf(SupplyCalculationException.class)
                    .satisfies(e -> assertThat(((SupplyCalculationException) e).errorCode())
                            .isEqualTo("ERR_SC_023"));
        }

        @Test
        @DisplayName("스크랩률이 [0,1) 밖이면 ERR_SC_024")
        void rejectsOutOfRangeScrapRate() {
            assertThatThrownBy(() -> gross.applyScrap(bd("1000"), bd("1.0")))
                    .isInstanceOf(SupplyCalculationException.class)
                    .satisfies(e -> assertThat(((SupplyCalculationException) e).errorCode())
                            .isEqualTo("ERR_SC_024"));
            assertThatThrownBy(() -> gross.applyScrap(bd("1000"), bd("-0.01")))
                    .isInstanceOf(SupplyCalculationException.class);
        }
    }

    @Nested
    @DisplayName("3·4단계 — 순소요량")
    class NetRequirement {

        @Test
        @DisplayName("기본 — 총소요 1000, 재고 300, 입고 200, 안전 100 → 600")
        void documentedCase() {
            assertThat(net.netRequirement(1L, bd("1000"), bd("300"), bd("200"), bd("100")))
                    .isEqualByComparingTo("600");
        }

        @Test
        @DisplayName("재고 과잉 — 총소요 100, 재고 500 → 0 (음수 절단)")
        void clampsNegativeToZero() {
            assertThat(net.netRequirement(1L, bd("100"), bd("500"), null, null))
                    .isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("안전재고 null은 0으로 간주한다")
        void nullSafetyStockIsZero() {
            assertThat(net.netRequirement(1L, bd("1000"), bd("300"), bd("200"), null))
                    .isEqualByComparingTo("500");
        }

        @Test
        @DisplayName("입고예정 null도 0으로 간주한다")
        void nullScheduledReceiptsIsZero() {
            assertThat(net.netRequirement(1L, bd("1000"), bd("300"), null, null))
                    .isEqualByComparingTo("700");
        }

        @Test
        @DisplayName("안전재고는 더한다 — 빼는 방향이면 재고가 항상 안전재고 아래로 깔린다")
        void safetyStockIncreasesRequirement() {
            BigDecimal without = net.netRequirement(1L, bd("1000"), bd("300"), null, null);
            BigDecimal with = net.netRequirement(1L, bd("1000"), bd("300"), null, bd("150"));

            assertThat(with).isGreaterThan(without);
            assertThat(with).isEqualByComparingTo("850");
        }

        @Test
        @DisplayName("현재고가 음수면 ERR_SC_041로 중단한다")
        void rejectsNegativeOnHand() {
            assertThatThrownBy(() -> net.netRequirement(42L, bd("1000"), bd("-1"), null, null))
                    .isInstanceOf(SupplyCalculationException.class)
                    .satisfies(e -> assertThat(((SupplyCalculationException) e).errorCode())
                            .isEqualTo("ERR_SC_041"));
        }

        @Test
        @DisplayName("순소요 0이면 결과 행을 만들지 않는다")
        void zeroCreatesNoResultRow() {
            BigDecimal zero = net.netRequirement(1L, bd("100"), bd("500"), null, null);

            assertThat(net.createsResultRow(zero)).isFalse();
            assertThat(net.createsResultRow(bd("0.000001"))).isTrue();
        }

        @Test
        @DisplayName("순소요량도 반올림하지 않고 scale 6을 유지한다")
        void keepsCalculationScale() {
            BigDecimal result = net.netRequirement(1L, bd("1000.5"), bd("300.25"), null, null);

            assertThat(result.scale()).isEqualTo(6);
            assertThat(result).isEqualByComparingTo("700.25");
        }
    }

    @Nested
    @DisplayName("다단계 반올림 누적 — 규칙 위반을 잡아내는 안전장치")
    class MultiLevelRounding {

        @Test
        @DisplayName("5레벨 전개에서 중간 정수 반올림이 일어나지 않는다")
        void noIntermediateIntegerRounding() {
            // 규칙 문서 5장 예시를 5레벨로 늘린 것.
            // 레벨마다 정수 반올림하면 최하위에서 눈에 띄게 벌어진다.
            BigDecimal qtyPerUnit = bd("0.333");
            BigDecimal actual = bd("1000");
            for (int level = 0; level < 5; level++) {
                actual = gross.componentRequirement(actual, qtyPerUnit, null);
            }

            assertThat(actual).isEqualByComparingTo("4.094691");

            // 절삭 없이 끝까지 간 정확값: 1000 × 0.333^5 = 4.094691316893
            BigDecimal exact = bd("1000");
            for (int level = 0; level < 5; level++) {
                exact = exact.multiply(qtyPerUnit);
            }
            assertThat(exact).isEqualByComparingTo("4.094691316893");

            // 레벨마다 정수로 반올림했다면
            BigDecimal rounded = bd("1000");
            for (int level = 0; level < 5; level++) {
                rounded = rounded.multiply(qtyPerUnit).setScale(0, java.math.RoundingMode.HALF_UP);
            }

            BigDecimal scaledError = exact.subtract(actual).abs();
            BigDecimal roundedError = exact.subtract(rounded).abs();

            assertThat(scaledError)
                    .as("scale 6 유지는 정확값과 사실상 차이가 없다")
                    .isLessThan(bd("0.000001"));
            assertThat(roundedError)
                    .as("레벨마다 반올림하면 오차가 세 자릿수 이상 벌어진다")
                    .isGreaterThan(scaledError.multiply(bd("1000")));
        }

        @Test
        @DisplayName("스크랩이 여러 레벨에 걸려도 누적 오차 없이 계산된다")
        void scrapAcrossLevels() {
            BigDecimal level1 = gross.componentRequirement(bd("1000"), bd("1.5"), bd("0.02"));
            BigDecimal level2 = gross.componentRequirement(level1, bd("0.333"), bd("0.01"));

            // 1000 × 1.5 × 1.02 = 1530
            assertThat(level1).isEqualByComparingTo("1530");
            // 1530 × 0.333 × 1.01 = 514.5849
            assertThat(level2).isEqualByComparingTo("514.5849");
        }
    }
}
