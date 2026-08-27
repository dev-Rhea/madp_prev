package com.madp.seed;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 더미 데이터 규모 검증.
 *
 * <p>규모를 줄여도 <b>BOM 구조는 남아야 한다.</b> 레벨이 접혀버리면 다단계 전개도
 * LLC 순서도 확인할 수 없어, 작은 데이터로 파이프라인을 검증한다는 목적 자체가 사라진다.
 */
@DisplayName("SeedSpec — 더미 데이터 규모")
class SeedSpecTest {

    @Nested
    @DisplayName("규모")
    class Scale {

        @Test
        @DisplayName("전체는 품목 10만")
        void fullIsHundredThousand() {
            assertThat(SeedSpec.full().totalItems()).isEqualTo(100_000);
        }

        @Test
        @DisplayName("small은 1/10")
        void smallIsTenThousand() {
            assertThat(SeedSpec.small().totalItems()).isEqualTo(10_000);
        }

        @Test
        @DisplayName("★ tiny는 정확히 100건이다")
        void tinyIsExactlyOneHundred() {
            assertThat(SeedSpec.tiny().totalItems())
                    .as("2 + 8 + 20 + 30 + 40")
                    .isEqualTo(100);
        }
    }

    @Nested
    @DisplayName("구조 보존")
    class Structure {

        @Test
        @DisplayName("★ 100건으로 줄여도 5단계가 그대로다")
        void tinyKeepsAllLevels() {
            SeedSpec tiny = SeedSpec.tiny();

            assertThat(tiny.levelCount()).isEqualTo(5);
            assertThat(tiny.deepestLevel()).isEqualTo(4);
        }

        @Test
        @DisplayName("어느 레벨도 비지 않는다 — 비면 그 아래가 통째로 끊긴다")
        void noLevelIsEmpty() {
            SeedSpec tiny = SeedSpec.tiny();

            for (int level = 0; level < tiny.levelCount(); level++) {
                assertThat(tiny.itemsAt(level))
                        .as("level %d", level)
                        .isPositive();
            }
        }

        @Test
        @DisplayName("레벨별 비율이 유지된다 — 아래로 갈수록 넓어지는 모양")
        void keepsLevelProportions() {
            SeedSpec tiny = SeedSpec.tiny();

            assertThat(tiny.itemsAt(0)).isEqualTo(2);
            assertThat(tiny.itemsAt(1)).isEqualTo(8);
            assertThat(tiny.itemsAt(2)).isEqualTo(20);
            assertThat(tiny.itemsAt(3)).isEqualTo(30);
            assertThat(tiny.itemsAt(4)).isEqualTo(40);
        }

        @Test
        @DisplayName("하위 품목 수 범위는 규모와 무관하다 — 구조를 얇게 만들지 않는다")
        void childRangeIsIndependentOfScale() {
            assertThat(SeedSpec.tiny().minChildren())
                    .isEqualTo(SeedSpec.full().minChildren());
            assertThat(SeedSpec.tiny().maxChildren())
                    .isEqualTo(SeedSpec.full().maxChildren());
        }
    }

    @Nested
    @DisplayName("잘못된 설정")
    class Invalid {

        @Test
        @DisplayName("scale은 0보다 크고 1 이하다")
        void rejectsScaleOutOfRange() {
            assertThatThrownBy(() -> new SeedSpec(0, 42L, SeedSpec.FULL_LEVEL_COUNTS, 1L, 1L))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new SeedSpec(1.5, 42L, SeedSpec.FULL_LEVEL_COUNTS, 1L, 1L))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("레벨이 하나뿐이면 BOM이 성립하지 않는다")
        void rejectsSingleLevel() {
            assertThatThrownBy(() -> new SeedSpec(1.0, 42L, new int[]{100}, 1L, 1L))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("하위 품목 범위가 뒤집히면 거부한다")
        void rejectsInvertedChildRange() {
            assertThatThrownBy(() -> SeedSpec.tiny().withChildren(8, 3))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
