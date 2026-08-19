package com.madp.domain.master.domain.entity;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Bom — 자기참조 BOM 엔티티")
class BomTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 9, 1);

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static Bom bom(BigDecimal scrapRate) {
        return Bom.create(1001L, 2001L, bd("2"), "EA", scrapRate, 1, TODAY);
    }

    @Nested
    @DisplayName("생성")
    class Creation {

        @Test
        @DisplayName("기본 생성")
        void create() {
            Bom bom = bom(bd("0.02"));

            assertThat(bom.getParentItemId()).isEqualTo(1001L);
            assertThat(bom.getChildItemId()).isEqualTo(2001L);
            assertThat(bom.getQtyPerUnit()).isEqualByComparingTo("2");
            assertThat(bom.getScrapRate()).isEqualByComparingTo("0.02");
            assertThat(bom.isActive()).isTrue();
        }

        @Test
        @DisplayName("유효기간 종료는 9999-12-31 — 리비전은 9월 몫")
        void effectiveToIsForever() {
            assertThat(bom(null).getEffectiveTo()).isEqualTo(LocalDate.of(9999, 12, 31));
            assertThat(Bom.FOREVER).isEqualTo(LocalDate.of(9999, 12, 31));
        }

        @Test
        @DisplayName("스크랩률이 null이면 0")
        void nullScrapRateBecomesZero() {
            assertThat(bom(null).getScrapRate()).isEqualByComparingTo("0");
        }
    }

    @Nested
    @DisplayName("자기참조 — ERR_SC_021")
    class SelfReference {

        @Test
        @DisplayName("부모와 자식이 같으면 순환 검증기까지 갈 것도 없이 거부한다")
        void rejectsSelfReference() {
            assertThatThrownBy(() -> Bom.create(1001L, 1001L, bd("1"), "EA", null, 0, TODAY))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> {
                        BusinessException ex = (BusinessException) e;
                        assertThat(ex.errorCode()).isEqualTo(ErrorCode.ERR_SC_021);
                        assertThat(ex.field()).isEqualTo("childItemId");
                    });
        }

        @Test
        @DisplayName("품목 ID가 없으면 거부한다")
        void rejectsNullIds() {
            assertThatThrownBy(() -> Bom.create(null, 2001L, bd("1"), "EA", null, 0, TODAY))
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> Bom.create(1001L, null, bd("1"), "EA", null, 0, TODAY))
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Nested
    @DisplayName("소요량 — ERR_SC_023")
    class QtyPerUnit {

        @Test
        @DisplayName("0 이하는 거부한다")
        void rejectsNonPositive() {
            assertThatThrownBy(() -> Bom.create(1001L, 2001L, BigDecimal.ZERO, "EA", null, 0, TODAY))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).errorCode())
                            .isEqualTo(ErrorCode.ERR_SC_023));
            assertThatThrownBy(() -> Bom.create(1001L, 2001L, bd("-1"), "EA", null, 0, TODAY))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("null도 거부한다")
        void rejectsNull() {
            assertThatThrownBy(() -> Bom.create(1001L, 2001L, null, "EA", null, 0, TODAY))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("소수 소요량은 허용한다 — 도료 0.035L")
        void allowsFractional() {
            assertThatCode(() -> Bom.create(1001L, 2001L, bd("0.035"), "L", null, 0, TODAY))
                    .doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("스크랩률 — ERR_SC_024")
    class ScrapRate {

        @Test
        @DisplayName("[0, 1) 범위만 허용한다")
        void rangeCheck() {
            assertThatCode(() -> bom(BigDecimal.ZERO)).doesNotThrowAnyException();
            assertThatCode(() -> bom(bd("0.9999"))).doesNotThrowAnyException();

            assertThatThrownBy(() -> bom(bd("1")))
                    .as("1 이상이면 소요량이 발산한다")
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).errorCode())
                            .isEqualTo(ErrorCode.ERR_SC_024));
            assertThatThrownBy(() -> bom(bd("-0.01")))
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Nested
    @DisplayName("변경")
    class Modification {

        @Test
        @DisplayName("수량과 스크랩률을 바꾼다")
        void changeQuantity() {
            Bom bom = bom(null);

            bom.changeQuantity(bd("5"), bd("0.03"));

            assertThat(bom.getQtyPerUnit()).isEqualByComparingTo("5");
            assertThat(bom.getScrapRate()).isEqualByComparingTo("0.03");
        }

        @Test
        @DisplayName("변경 시에도 같은 규칙이 적용된다")
        void changeIsValidated() {
            Bom bom = bom(null);

            assertThatThrownBy(() -> bom.changeQuantity(BigDecimal.ZERO, null))
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> bom.changeQuantity(bd("1"), bd("1.5")))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("비활성화해도 행은 남는다 — 과거 전개의 근거")
        void deactivate() {
            Bom bom = bom(null);

            bom.deactivate();

            assertThat(bom.isActive()).isFalse();
            assertThat(bom.getChildItemId()).isEqualTo(2001L);
        }
    }

    @Nested
    @DisplayName("유효기간 판정")
    class Effectivity {

        @Test
        @DisplayName("시작일 이후이고 활성이면 유효하다")
        void effectiveOn() {
            Bom bom = bom(null);

            assertThat(bom.isEffectiveOn(TODAY)).isTrue();
            assertThat(bom.isEffectiveOn(TODAY.plusYears(10))).isTrue();
            assertThat(bom.isEffectiveOn(TODAY.minusDays(1))).isFalse();
        }

        @Test
        @DisplayName("비활성이면 어느 시점에도 유효하지 않다")
        void inactiveIsNeverEffective() {
            Bom bom = bom(null);
            bom.deactivate();

            assertThat(bom.isEffectiveOn(TODAY)).isFalse();
        }
    }
}
