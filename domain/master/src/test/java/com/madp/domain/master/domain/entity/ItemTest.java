package com.madp.domain.master.domain.entity;

import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Item — 품목 엔티티")
class ItemTest {

    private static Item fert() {
        return Item.create("FG-A", "완성차 A", ItemType.FERT, "EA", 1L);
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    @Nested
    @DisplayName("생성")
    class Creation {

        @Test
        @DisplayName("필수 값으로 생성한다")
        void create() {
            Item item = fert();

            assertThat(item.getItemCode()).isEqualTo("FG-A");
            assertThat(item.getName()).isEqualTo("완성차 A");
            assertThat(item.getItemType()).isEqualTo(ItemType.FERT);
            assertThat(item.isDeleted()).isFalse();
        }

        @Test
        @DisplayName("코드와 이름의 공백을 다듬는다")
        void trimsInput() {
            Item item = Item.create("  FG-A  ", "  완성차 A  ", ItemType.FERT, "EA", 1L);

            assertThat(item.getItemCode()).isEqualTo("FG-A");
            assertThat(item.getName()).isEqualTo("완성차 A");
        }

        @Test
        @DisplayName("코드가 비면 거부한다")
        void rejectsBlankCode() {
            assertThatThrownBy(() -> Item.create("  ", "이름", ItemType.FERT, "EA", 1L))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).field()).isEqualTo("itemCode"));
        }

        @Test
        @DisplayName("품목 유형이 없으면 ERR_SC_003")
        void rejectsNullType() {
            assertThatThrownBy(() -> Item.create("FG-A", "이름", null, "EA", 1L))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).errorCode())
                            .isEqualTo(ErrorCode.ERR_SC_003));
        }
    }

    @Nested
    @DisplayName("계획 파라미터 검증 — MRP 입력을 등록 시점에 막는다")
    class PlanningPolicy {

        @Test
        @DisplayName("정상 설정")
        void valid() {
            Item item = fert().withPlanningPolicy(
                    7, LotSizingPolicy.FOQ, bd("500"), null, bd("100"), bd("25"), bd("50"));

            assertThat(item.getLeadTimeDays()).isEqualTo(7);
            assertThat(item.getLotSizingPolicy()).isEqualTo(LotSizingPolicy.FOQ);
            assertThat(item.getLotSize()).isEqualByComparingTo("500");
        }

        @Test
        @DisplayName("리드타임이 음수면 ERR_SC_004")
        void rejectsNegativeLeadTime() {
            assertThatThrownBy(() -> fert().withPlanningPolicy(
                    -1, null, null, null, null, null, null))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> {
                        BusinessException ex = (BusinessException) e;
                        assertThat(ex.errorCode()).isEqualTo(ErrorCode.ERR_SC_004);
                        assertThat(ex.field()).isEqualTo("leadTimeDays");
                    });
        }

        @Test
        @DisplayName("리드타임 0은 당일 조달로 허용된다")
        void allowsZeroLeadTime() {
            assertThatCode(() -> fert().withPlanningPolicy(
                    0, null, null, null, null, null, null)).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("리드타임 null도 허용한다 — MRP가 ERR_SC_904로 기록하고 skip한다")
        void allowsNullLeadTime() {
            Item item = fert().withPlanningPolicy(null, null, null, null, null, null, null);

            assertThat(item.getLeadTimeDays()).isNull();
        }

        @Test
        @DisplayName("FOQ인데 lotSize가 없으면 ERR_SC_005 — 배치 도중이 아니라 지금 막는다")
        void foqRequiresLotSize() {
            assertThatThrownBy(() -> fert().withPlanningPolicy(
                    7, LotSizingPolicy.FOQ, null, null, null, null, null))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> {
                        BusinessException ex = (BusinessException) e;
                        assertThat(ex.errorCode()).isEqualTo(ErrorCode.ERR_SC_005);
                        assertThat(ex.field()).isEqualTo("lotSize");
                    });
        }

        @Test
        @DisplayName("FOQ에 lotSize 0도 거부한다")
        void foqRejectsZeroLotSize() {
            assertThatThrownBy(() -> fert().withPlanningPolicy(
                    7, LotSizingPolicy.FOQ, BigDecimal.ZERO, null, null, null, null))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("POQ는 poqPeriods가 필요하다")
        void poqRequiresPeriods() {
            assertThatThrownBy(() -> fert().withPlanningPolicy(
                    7, LotSizingPolicy.POQ, null, null, null, null, null))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).field())
                            .isEqualTo("poqPeriods"));
        }

        @Test
        @DisplayName("L4L은 추가 파라미터가 없어도 된다")
        void l4lNeedsNothing() {
            assertThatCode(() -> fert().withPlanningPolicy(
                    7, LotSizingPolicy.L4L, null, null, null, null, null))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("수량 파라미터가 음수면 거부한다")
        void rejectsNegativeQuantities() {
            assertThatThrownBy(() -> fert().withPlanningPolicy(
                    7, null, null, null, bd("-1"), null, null))
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> fert().withPlanningPolicy(
                    7, null, null, null, null, null, bd("-1")))
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Nested
    @DisplayName("수정")
    class Update {

        @Test
        @DisplayName("이름과 유형을 바꾼다")
        void update() {
            Item item = fert();

            item.update("완성차 B", ItemType.HALB, "SET", 2L);

            assertThat(item.getName()).isEqualTo("완성차 B");
            assertThat(item.getItemType()).isEqualTo(ItemType.HALB);
            assertThat(item.getUnit()).isEqualTo("SET");
        }

        @Test
        @DisplayName("코드는 바꿀 수 없다 — 수정 API에 필드 자체가 없다")
        void codeIsImmutable() {
            Item item = fert();

            item.update("다른 이름", ItemType.HALB, "SET", 2L);

            assertThat(item.getItemCode())
                    .as("외부 시스템과 계획 이력이 코드로 품목을 식별한다")
                    .isEqualTo("FG-A");
        }
    }

    @Nested
    @DisplayName("논리 삭제")
    class Deletion {

        @Test
        @DisplayName("삭제해도 데이터는 남는다")
        void softDelete() {
            Item item = fert();

            item.delete();

            assertThat(item.isDeleted()).isTrue();
            assertThat(item.getItemCode())
                    .as("과거 MRP 결과를 해석하려면 품목이 남아 있어야 한다")
                    .isEqualTo("FG-A");
        }

        @Test
        @DisplayName("두 번 삭제해도 무해하다")
        void idempotent() {
            Item item = fert();

            item.delete();
            item.delete();

            assertThat(item.isDeleted()).isTrue();
        }

        @Test
        @DisplayName("복원할 수 있다")
        void restore() {
            Item item = fert();
            item.delete();

            item.restore();

            assertThat(item.isDeleted()).isFalse();
        }
    }

    @Nested
    @DisplayName("품목 유형 규칙")
    class TypeRules {

        @Test
        @DisplayName("ROH는 하위 품목을 가질 수 없다 — BOM 등록 시 ERR_SC_022")
        void rohCannotHaveComponents() {
            assertThat(ItemType.ROH.canHaveComponents()).isFalse();
            assertThat(ItemType.FERT.canHaveComponents()).isTrue();
            assertThat(ItemType.HALB.canHaveComponents()).isTrue();
        }

        @Test
        @DisplayName("반제품은 상위이자 하위다 — 단일 테이블로 통합한 이유")
        void halbIsBoth() {
            assertThat(ItemType.HALB.canHaveComponents())
                    .as("완제품처럼 하위를 가질 수 있고")
                    .isTrue();
            assertThat(ItemType.HALB.isManufactured())
                    .as("동시에 생산 대상이다")
                    .isTrue();
        }

        @Test
        @DisplayName("생산 여부가 order_type(WO/PO) 판단의 기본 근거다")
        void manufacturedDecidesOrderType() {
            assertThat(ItemType.FERT.isManufactured()).isTrue();
            assertThat(ItemType.HALB.isManufactured()).isTrue();
            assertThat(ItemType.ROH.isManufactured()).isFalse();
        }

        @Test
        @DisplayName("엔티티가 유형 규칙을 위임한다")
        void entityDelegates() {
            Item roh = Item.create("RM-BOLT", "볼트", ItemType.ROH, "EA", 1L);

            assertThat(roh.canHaveComponents()).isFalse();
            assertThat(fert().canHaveComponents()).isTrue();
        }
    }
}
