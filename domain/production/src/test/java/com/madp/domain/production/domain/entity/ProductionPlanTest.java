package com.madp.domain.production.domain.entity;

import com.madp.common.event.ProductionPlanConfirmedEvent;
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

@DisplayName("ProductionPlan — 생산계획 (MPS)")
class ProductionPlanTest {

    private static final LocalDate SEP_15 = LocalDate.of(2026, 9, 15);
    private static final Instant NOW = Instant.parse("2026-08-19T01:00:00Z");

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static ProductionPlan plan() {
        return ProductionPlan.create(1L, 10L, 100L, null, 500L, SEP_15, bd("476"));
    }

    /** JPA가 채우는 ID를 리플렉션으로 심는다. confirm()이 식별자를 요구하기 때문이다. */
    private static ProductionPlan persisted(long id) {
        ProductionPlan plan = plan();
        try {
            java.lang.reflect.Field field = ProductionPlan.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(plan, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return plan;
    }

    @Nested
    @DisplayName("생성")
    class Creation {

        @Test
        @DisplayName("기본 생성은 DRAFT")
        void create() {
            ProductionPlan plan = plan();

            assertThat(plan.getStatus()).isEqualTo(ProductionPlanStatus.DRAFT);
            assertThat(plan.getPlanDate()).isEqualTo(SEP_15);
            assertThat(plan.getPlannedQty()).isEqualByComparingTo("476");
            assertThat(plan.hasLine()).isTrue();
        }

        @Test
        @DisplayName("라인 미배정도 허용한다 — 월→일 분배 결과가 그렇다")
        void allowsNullLine() {
            ProductionPlan plan = ProductionPlan.create(
                    1L, null, 100L, null, 500L, SEP_15, bd("476"));

            assertThat(plan.getLineId()).isNull();
            assertThat(plan.hasLine())
                    .as("라인이 없으면 CAPA 검증 대상이 아니다")
                    .isFalse();
        }

        @Test
        @DisplayName("근거 수요계획 없이도 등록된다 — 수동 계획")
        void allowsNullDemandPlan() {
            assertThatCode(() -> ProductionPlan.create(
                    1L, 10L, 100L, null, null, SEP_15, bd("100")))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("계획 수량이 0 이하면 거부한다")
        void rejectsNonPositiveQty() {
            assertThatThrownBy(() -> ProductionPlan.create(
                    1L, 10L, 100L, null, null, SEP_15, BigDecimal.ZERO))
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> ProductionPlan.create(
                    1L, 10L, 100L, null, null, SEP_15, bd("-1")))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("공장·품목·날짜는 필수")
        void requiresKeyFields() {
            assertThatThrownBy(() -> ProductionPlan.create(
                    null, 10L, 100L, null, null, SEP_15, bd("1")))
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> ProductionPlan.create(
                    1L, 10L, null, null, null, SEP_15, bd("1")))
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> ProductionPlan.create(
                    1L, 10L, 100L, null, null, null, bd("1")))
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Nested
    @DisplayName("확정 — MRP 트리거")
    class Confirm {

        @Test
        @DisplayName("확정하면 이벤트가 나온다")
        void confirm() {
            ProductionPlan plan = persisted(2001L);

            plan.confirm(NOW);
            ProductionPlanConfirmedEvent event = plan.confirmedEvent();

            assertThat(plan.getStatus()).isEqualTo(ProductionPlanStatus.CONFIRMED);
            assertThat(plan.getConfirmedAt()).isEqualTo(NOW);
            assertThat(event.eventType()).isEqualTo("production.plan.confirmed");
            assertThat(event.productionPlanId()).isEqualTo(2001L);
            assertThat(event.planDate())
                    .as("MRP의 소요일 기준이 된다")
                    .isEqualTo(SEP_15);
            assertThat(event.plannedQty()).isEqualByComparingTo("476");
        }

        @Test
        @DisplayName("확정 전에는 확정 이벤트를 만들 수 없다 — 저장·flush 뒤에 만들어야 버전이 맞다")
        void eventRequiresConfirmation() {
            ProductionPlan plan = persisted(2001L);

            assertThatThrownBy(plan::confirmedEvent)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("not confirmed");
        }

        @Test
        @DisplayName("중복 확정은 ERR_PP_012")
        void rejectsDoubleConfirm() {
            ProductionPlan plan = persisted(2001L);
            plan.confirm(NOW);

            assertThatThrownBy(() -> plan.confirm(NOW))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).errorCode())
                            .isEqualTo(ErrorCode.ERR_PP_012));
        }

        @Test
        @DisplayName("영속화 전에는 확정할 수 없다")
        void rejectsUnpersisted() {
            assertThatThrownBy(() -> plan().confirm(NOW))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("never persisted");
        }

        @Test
        @DisplayName("확정 후에는 수정할 수 없다 — ERR_PP_011")
        void confirmedIsImmutable() {
            ProductionPlan plan = persisted(2001L);
            plan.confirm(NOW);

            assertThatThrownBy(() -> plan.update(10L, bd("500")))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).errorCode())
                            .isEqualTo(ErrorCode.ERR_PP_011));
        }

        @Test
        @DisplayName("확정 후에는 삭제·라인 배정도 막힌다")
        void confirmedIsLocked() {
            ProductionPlan plan = persisted(2001L);
            plan.confirm(NOW);

            assertThatThrownBy(plan::requireDeletable).isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> plan.assignLine(20L)).isInstanceOf(BusinessException.class);
        }
    }

    @Nested
    @DisplayName("DRAFT 조작")
    class DraftOperations {

        @Test
        @DisplayName("수량과 라인을 바꾼다")
        void update() {
            ProductionPlan plan = plan();

            plan.update(20L, bd("600"));

            assertThat(plan.getLineId()).isEqualTo(20L);
            assertThat(plan.getPlannedQty()).isEqualByComparingTo("600");
        }

        @Test
        @DisplayName("라인만 따로 배정할 수 있다 — 능력 검토 후")
        void assignLine() {
            ProductionPlan plan = ProductionPlan.create(
                    1L, null, 100L, null, null, SEP_15, bd("100"));

            plan.assignLine(30L);

            assertThat(plan.getLineId()).isEqualTo(30L);
            assertThat(plan.hasLine()).isTrue();
        }

        @Test
        @DisplayName("수정 시에도 수량 규칙이 적용된다")
        void updateIsValidated() {
            ProductionPlan plan = plan();

            assertThatThrownBy(() -> plan.update(10L, BigDecimal.ZERO))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("DRAFT는 삭제 가능하다")
        void deletable() {
            assertThatCode(plan()::requireDeletable).doesNotThrowAnyException();
        }
    }
}
