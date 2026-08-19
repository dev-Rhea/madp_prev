package com.madp.domain.production.domain.service;

import com.madp.domain.production.domain.vo.ForecastConsumptionResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 「날짜·수량 계산 규칙」 9장 Forecast Consumption을 고정한다.
 */
@DisplayName("ForecastConsumptionCalculator — 예측 소진")
class ForecastConsumptionCalculatorTest {

    private final ForecastConsumptionCalculator calculator = new ForecastConsumptionCalculator();

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    @Nested
    @DisplayName("규칙 문서 기대값 표")
    class DocumentedCases {

        @Test
        @DisplayName("예측 5000, 확정 3000 → 2000 + 3000 = 5000")
        void partiallyConsumed() {
            ForecastConsumptionResult result = calculator.consume(bd("5000"), bd("3000"));

            assertThat(result.unconsumedForecast()).isEqualByComparingTo("2000");
            assertThat(result.grossDemand()).isEqualByComparingTo("5000");
        }

        @Test
        @DisplayName("예측 5000, 확정 6000 → 0 + 6000 = 6000")
        void overConsumed() {
            ForecastConsumptionResult result = calculator.consume(bd("5000"), bd("6000"));

            assertThat(result.unconsumedForecast()).isEqualByComparingTo("0");
            assertThat(result.grossDemand()).isEqualByComparingTo("6000");
        }

        @Test
        @DisplayName("예측 5000, 확정 0 → 5000 + 0 = 5000")
        void notConsumed() {
            ForecastConsumptionResult result = calculator.consume(bd("5000"), BigDecimal.ZERO);

            assertThat(result.unconsumedForecast()).isEqualByComparingTo("5000");
            assertThat(result.grossDemand()).isEqualByComparingTo("5000");
        }
    }

    @Nested
    @DisplayName("이중 계상 방지")
    class NoDoubleCount {

        @Test
        @DisplayName("확정 수요가 예측 이내면 총수요는 예측과 같다 — 그냥 더하면 8000이 된다")
        void grossStaysAtForecast() {
            assertThat(calculator.grossDemand(bd("5000"), bd("3000")))
                    .isEqualByComparingTo("5000")
                    .isNotEqualByComparingTo(bd("5000").add(bd("3000")));
        }

        @Test
        @DisplayName("확정이 늘어도 예측 이내면 총수요는 그대로다")
        void invariantWithinForecast() {
            for (String confirmed : new String[]{"0", "1000", "2500", "4999", "5000"}) {
                assertThat(calculator.grossDemand(bd("5000"), bd(confirmed)))
                        .as("confirmed=%s", confirmed)
                        .isEqualByComparingTo("5000");
            }
        }

        @Test
        @DisplayName("예측을 넘어선 만큼만 총수요가 늘어난다")
        void growsOnlyBeyondForecast() {
            assertThat(calculator.grossDemand(bd("5000"), bd("5001")))
                    .isEqualByComparingTo("5001");
            assertThat(calculator.grossDemand(bd("5000"), bd("8000")))
                    .isEqualByComparingTo("8000");
        }
    }

    @Nested
    @DisplayName("소진 상태")
    class ConsumptionState {

        @Test
        @DisplayName("소진량은 min(예측, 확정)이다")
        void consumedIsMinimum() {
            assertThat(calculator.consume(bd("5000"), bd("3000")).consumedQty())
                    .isEqualByComparingTo("3000");
            assertThat(calculator.consume(bd("5000"), bd("6000")).consumedQty())
                    .as("예측보다 더 깎을 수는 없다")
                    .isEqualByComparingTo("5000");
        }

        @Test
        @DisplayName("완전 소진 여부를 알려준다 — 예측 과소 산정 신호")
        void fullyConsumed() {
            assertThat(calculator.consume(bd("5000"), bd("3000")).isFullyConsumed()).isFalse();
            assertThat(calculator.consume(bd("5000"), bd("5000")).isFullyConsumed()).isTrue();
            assertThat(calculator.consume(bd("5000"), bd("6000")).isFullyConsumed()).isTrue();
        }

        @Test
        @DisplayName("예측 초과분을 알려준다")
        void overrun() {
            assertThat(calculator.consume(bd("5000"), bd("6000")).overrun())
                    .isEqualByComparingTo("1000");
            assertThat(calculator.consume(bd("5000"), bd("3000")).overrun())
                    .isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("예측이 0이면 확정 수요가 곧 총수요다")
        void noForecast() {
            ForecastConsumptionResult result = calculator.consume(BigDecimal.ZERO, bd("3000"));

            assertThat(result.grossDemand()).isEqualByComparingTo("3000");
            assertThat(result.isFullyConsumed())
                    .as("예측 자체가 없으면 '완전 소진'이 아니다")
                    .isFalse();
        }
    }

    @Nested
    @DisplayName("소진량이 별도 관리되는 경우")
    class ExplicitConsumed {

        @Test
        @DisplayName("공식을 문자 그대로 적용한다")
        void literalFormula() {
            // max(5000 - 1000, 0) + 3000
            ForecastConsumptionResult result =
                    calculator.consume(bd("5000"), bd("1000"), bd("3000"));

            assertThat(result.unconsumedForecast()).isEqualByComparingTo("4000");
            assertThat(result.grossDemand()).isEqualByComparingTo("7000");
        }

        @Test
        @DisplayName("소진량이 예측을 넘어도 미소진은 0에서 멈춘다")
        void clampsAtZero() {
            ForecastConsumptionResult result =
                    calculator.consume(bd("5000"), bd("9000"), bd("3000"));

            assertThat(result.unconsumedForecast()).isEqualByComparingTo("0");
            assertThat(result.grossDemand()).isEqualByComparingTo("3000");
        }
    }

    @Nested
    @DisplayName("경계")
    class Guards {

        @Test
        @DisplayName("null은 0으로 간주한다")
        void nullIsZero() {
            assertThat(calculator.consume(null, null).grossDemand()).isEqualByComparingTo("0");
            assertThat(calculator.consume(bd("100"), null).grossDemand())
                    .isEqualByComparingTo("100");
            assertThat(calculator.consume(null, bd("100")).grossDemand())
                    .isEqualByComparingTo("100");
        }

        @Test
        @DisplayName("음수는 거부한다")
        void rejectsNegative() {
            assertThatThrownBy(() -> calculator.consume(bd("-1"), bd("100")))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> calculator.consume(bd("100"), bd("-1")))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("소수 수량도 정확히 계산한다")
        void fractional() {
            assertThat(calculator.grossDemand(bd("5000.5"), bd("3000.25")))
                    .isEqualByComparingTo("5000.5");
        }
    }
}
