package com.madp.domain.demand.domain.entity;

import com.madp.common.event.DemandPlanConfirmedEvent;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("DemandPlan — 수요계획")
class DemandPlanTest {

    private static final YearMonth SEP = YearMonth.of(2026, 9);
    private static final YearMonth CURRENT = YearMonth.of(2026, 8);
    private static final Instant NOW = Instant.parse("2026-08-18T01:00:00Z");

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static DemandPlan plan() {
        return DemandPlan.create(1L, 100L, null, SEP, bd("5000"), CURRENT);
    }

    /**
     * 영속화된 것처럼 ID를 심는다.
     *
     * <p>{@code confirm()}은 ID를 요구한다 — 식별자 없는 애그리거트의 이벤트는 구독자가
     * 무엇을 가리키는지 알 수 없기 때문이다. JPA가 채워주는 값이라 단위 테스트에서는
     * 리플렉션으로 대신한다.
     */
    private static DemandPlan persisted(long id) {
        DemandPlan plan = plan();
        setField(plan, "id", id);
        return plan;
    }

    private static void setField(Object target, String name, Object value) {
        try {
            java.lang.reflect.Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("failed to set " + name, e);
        }
    }

    @Nested
    @DisplayName("생성")
    class Creation {

        @Test
        @DisplayName("기본 생성은 DRAFT")
        void create() {
            DemandPlan plan = plan();

            assertThat(plan.getStatus()).isEqualTo(DemandPlanStatus.DRAFT);
            assertThat(plan.getTargetQty()).isEqualByComparingTo("5000");
            assertThat(plan.getConsumedQty()).isEqualByComparingTo("0");
            assertThat(plan.getConfirmedAt()).isNull();
        }

        @Test
        @DisplayName("사양 미지정도 허용한다 — 품목 전체 수요")
        void allowsNullVariant() {
            assertThat(plan().getVariantId()).isNull();
        }

        @Test
        @DisplayName("목표 수량이 0 이하면 ERR_DM_007")
        void rejectsNonPositiveQty() {
            assertThatThrownBy(() -> DemandPlan.create(1L, 100L, null, SEP, BigDecimal.ZERO, CURRENT))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).errorCode())
                            .isEqualTo(ErrorCode.ERR_DM_007));
            assertThatThrownBy(() -> DemandPlan.create(1L, 100L, null, SEP, bd("-1"), CURRENT))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("과거 연월이면 ERR_DM_009")
        void rejectsPastMonth() {
            assertThatThrownBy(() ->
                    DemandPlan.create(1L, 100L, null, YearMonth.of(2026, 7), bd("100"), CURRENT))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).errorCode())
                            .isEqualTo(ErrorCode.ERR_DM_009));
        }

        @Test
        @DisplayName("당월은 허용한다")
        void allowsCurrentMonth() {
            assertThatCode(() -> DemandPlan.create(1L, 100L, null, CURRENT, bd("100"), CURRENT))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("연월이 없으면 ERR_DM_008")
        void rejectsNullYearMonth() {
            assertThatThrownBy(() -> DemandPlan.create(1L, 100L, null, null, bd("100"), CURRENT))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).errorCode())
                            .isEqualTo(ErrorCode.ERR_DM_008));
        }
    }

    @Nested
    @DisplayName("확정")
    class Confirm {

        @Test
        @DisplayName("확정하면 상태와 시각이 기록되고 이벤트가 나온다")
        void confirm() {
            DemandPlan plan = persisted(1001L);

            DemandPlanConfirmedEvent event = plan.confirm(NOW);

            assertThat(plan.getStatus()).isEqualTo(DemandPlanStatus.CONFIRMED);
            assertThat(plan.getConfirmedAt()).isEqualTo(NOW);
            assertThat(event.eventType()).isEqualTo("demand.plan.confirmed");
            assertThat(event.yearMonth()).isEqualTo("2026-09");
            assertThat(event.targetQty()).isEqualByComparingTo("5000");
            assertThat(event.occurredAt()).isEqualTo(NOW);
        }

        @Test
        @DisplayName("영속화되지 않은 계획은 확정할 수 없다 — 이벤트가 무엇을 가리키는지 알 수 없다")
        void rejectsUnpersisted() {
            assertThatThrownBy(() -> plan().confirm(NOW))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("never persisted");
        }

        @Test
        @DisplayName("중복 확정은 ERR_DM_005")
        void rejectsDoubleConfirm() {
            DemandPlan plan = persisted(1001L);
            plan.confirm(NOW);

            assertThatThrownBy(() -> plan.confirm(NOW))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).errorCode())
                            .isEqualTo(ErrorCode.ERR_DM_005));
        }

        @Test
        @DisplayName("확정 후에는 수정할 수 없다 — ERR_DM_003")
        void confirmedIsImmutable() {
            DemandPlan plan = persisted(1001L);
            plan.confirm(NOW);

            assertThatThrownBy(() -> plan.changeTargetQty(bd("6000")))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).errorCode())
                            .isEqualTo(ErrorCode.ERR_DM_003));
        }

        @Test
        @DisplayName("확정 후에는 삭제할 수 없다 — ERR_DM_004")
        void confirmedIsNotDeletable() {
            DemandPlan plan = persisted(1001L);
            plan.confirm(NOW);

            assertThatThrownBy(plan::requireDeletable)
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).errorCode())
                            .isEqualTo(ErrorCode.ERR_DM_004));
        }
    }

    @Nested
    @DisplayName("수정 · 삭제 (DRAFT)")
    class DraftOperations {

        @Test
        @DisplayName("DRAFT는 수량을 바꿀 수 있다")
        void changeQty() {
            DemandPlan plan = plan();

            plan.changeTargetQty(bd("7000"));

            assertThat(plan.getTargetQty()).isEqualByComparingTo("7000");
        }

        @Test
        @DisplayName("수정 시에도 수량 규칙이 적용된다")
        void changeIsValidated() {
            DemandPlan plan = plan();

            assertThatThrownBy(() -> plan.changeTargetQty(BigDecimal.ZERO))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("DRAFT는 삭제 가능하다")
        void deletable() {
            assertThatCode(plan()::requireDeletable).doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("Forecast Consumption — 이중 계상 방지")
    class Consumption {

        @Test
        @DisplayName("확정 수요만큼 예측이 소진된다")
        void consume() {
            DemandPlan plan = plan();

            plan.consume(bd("3000"));

            assertThat(plan.getConsumedQty()).isEqualByComparingTo("3000");
            assertThat(plan.unconsumedForecast()).isEqualByComparingTo("2000");
        }

        @Test
        @DisplayName("소진량은 목표 수량을 넘지 않는다 — 예측보다 더 깎을 수는 없다")
        void cappedAtTarget() {
            DemandPlan plan = plan();

            plan.consume(bd("6000"));

            assertThat(plan.getConsumedQty()).isEqualByComparingTo("5000");
            assertThat(plan.unconsumedForecast()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("여러 번 소진하면 누적된다")
        void accumulates() {
            DemandPlan plan = plan();

            plan.consume(bd("1000"));
            plan.consume(bd("1500"));

            assertThat(plan.getConsumedQty()).isEqualByComparingTo("2500");
            assertThat(plan.unconsumedForecast()).isEqualByComparingTo("2500");
        }

        @Test
        @DisplayName("0 이하 소진은 무시한다")
        void ignoresNonPositive() {
            DemandPlan plan = plan();

            plan.consume(BigDecimal.ZERO);
            plan.consume(bd("-100"));
            plan.consume(null);

            assertThat(plan.getConsumedQty()).isEqualByComparingTo("0");
        }
    }

    @Nested
    @DisplayName("이벤트 계약")
    class EventContract {

        @Test
        @DisplayName("payload에 엔티티가 아니라 값만 담는다")
        void carriesValuesOnly() {
            DemandPlanConfirmedEvent event = persisted(1001L).confirm(NOW);

            assertThat(event.yearMonth())
                    .as("YearMonth가 아니라 문자열 — 9월에 Kafka payload로 그대로 나간다")
                    .isInstanceOf(String.class);
            assertThat(event.aggregateId()).isEqualTo(event.demandPlanId());
        }

        @Test
        @DisplayName("aggregateVersion을 싣는다 — 9월 stale 판정 기준")
        void carriesVersion() {
            DemandPlanConfirmedEvent event = persisted(1001L).confirm(NOW);

            // 영속화 전이라 null이지만 필드가 계약에 있다는 것이 중요하다
            assertThat(event.aggregateVersion()).isEqualTo(event.version());
        }

        @Test
        @DisplayName("필수 필드가 없으면 이벤트를 만들 수 없다")
        void rejectsIncomplete() {
            assertThatThrownBy(() -> new DemandPlanConfirmedEvent(
                    null, 1L, 1L, 1L, null, "2026-09", bd("1"), NOW))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> new DemandPlanConfirmedEvent(
                    1L, 1L, 1L, 1L, null, "2026-09", bd("1"), null))
                    .isInstanceOf(NullPointerException.class);
        }
    }
}
