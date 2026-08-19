package com.madp.domain.master.domain.entity;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("단순 마스터 엔티티 5종")
class MasterEntityTest {

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    @Nested
    @DisplayName("Plant")
    class Plants {

        @Test
        @DisplayName("timezone을 생략하면 Asia/Seoul")
        void defaultTimezone() {
            Plant plant = Plant.create("P1", "울산공장", null);

            assertThat(plant.getTimezone()).isEqualTo("Asia/Seoul");
            assertThat(plant.zoneId()).isEqualTo(ZoneId.of("Asia/Seoul"));
            assertThat(plant.isActive()).isTrue();
        }

        @Test
        @DisplayName("유효한 timezone은 그대로 쓴다")
        void explicitTimezone() {
            assertThat(Plant.create("P2", "체코공장", "Europe/Prague").getTimezone())
                    .isEqualTo("Europe/Prague");
        }

        @Test
        @DisplayName("잘못된 timezone은 등록 시점에 거부한다 — 나중에 파싱하다 터지면 원인을 못 찾는다")
        void rejectsInvalidTimezone() {
            assertThatThrownBy(() -> Plant.create("P3", "공장", "Not/AZone"))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).field()).isEqualTo("timezone"));
        }

        @Test
        @DisplayName("코드와 이름은 필수")
        void requiresCodeAndName() {
            assertThatThrownBy(() -> Plant.create(" ", "이름", null))
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> Plant.create("P1", " ", null))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("비활성화·활성화")
        void toggleActive() {
            Plant plant = Plant.create("P1", "울산공장", null);

            plant.deactivate();
            assertThat(plant.isActive()).isFalse();

            plant.activate();
            assertThat(plant.isActive()).isTrue();
        }
    }

    @Nested
    @DisplayName("Line")
    class Lines {

        @Test
        @DisplayName("기본 생성")
        void create() {
            Line line = Line.create(1L, "L1", "조립1라인", bd("500"), "PAINT-RED");

            assertThat(line.getPlantId()).isEqualTo(1L);
            assertThat(line.getDailyCapacity()).isEqualByComparingTo("500");
            assertThat(line.getSetupGroup()).isEqualTo("PAINT-RED");
            assertThat(line.hasCapacity()).isTrue();
        }

        @Test
        @DisplayName("일일 생산능력이 0 이하면 ERR_PP_004")
        void rejectsNonPositiveCapacity() {
            assertThatThrownBy(() -> Line.create(1L, "L1", "라인", BigDecimal.ZERO, null))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).errorCode())
                            .isEqualTo(ErrorCode.ERR_PP_004));
            assertThatThrownBy(() -> Line.create(1L, "L1", "라인", bd("-1"), null))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("CAPA 미설정은 허용 — 무한 능력으로 본다")
        void allowsNullCapacity() {
            Line line = Line.create(1L, "L1", "라인", null, null);

            assertThat(line.hasCapacity()).isFalse();
            assertThat(line.exceedsCapacity(bd("999999"))).isFalse();
        }

        @Test
        @DisplayName("CAPA 초과 판정 — 월→일 분배의 ERR_PP_014 근거")
        void exceedsCapacity() {
            Line line = Line.create(1L, "L1", "라인", bd("500"), null);

            assertThat(line.exceedsCapacity(bd("620"))).isTrue();
            assertThat(line.exceedsCapacity(bd("500"))).as("같으면 초과가 아니다").isFalse();
            assertThat(line.exceedsCapacity(bd("400"))).isFalse();
            assertThat(line.exceedsCapacity(null)).isFalse();
        }

        @Test
        @DisplayName("plantId는 필수 — 스키마 간 FK가 없으므로 여기서 막는다")
        void requiresPlantId() {
            assertThatThrownBy(() -> Line.create(null, "L1", "라인", null, null))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("수정 시에도 CAPA 규칙이 적용된다")
        void updateIsValidated() {
            Line line = Line.create(1L, "L1", "라인", bd("500"), null);

            assertThatThrownBy(() -> line.update("라인", BigDecimal.ZERO, null))
                    .isInstanceOf(BusinessException.class);
            assertThatCode(() -> line.update("새 라인", bd("600"), "G2")).doesNotThrowAnyException();
            assertThat(line.getDailyCapacity()).isEqualByComparingTo("600");
        }
    }

    @Nested
    @DisplayName("Variant")
    class Variants {

        @Test
        @DisplayName("기본 생성")
        void create() {
            Variant variant = Variant.create("V1", 100L, "가솔린 2.0", "[\"SUNROOF\"]");

            assertThat(variant.getVariantCode()).isEqualTo("V1");
            assertThat(variant.getItemId()).isEqualTo(100L);
            assertThat(variant.getOptionJson()).isEqualTo("[\"SUNROOF\"]");
        }

        @Test
        @DisplayName("itemId는 필수")
        void requiresItemId() {
            assertThatThrownBy(() -> Variant.create("V1", null, "이름", null))
                    .isInstanceOf(BusinessException.class);
        }

        @Test
        @DisplayName("옵션 없이도 등록된다")
        void allowsNoOptions() {
            assertThat(Variant.create("V1", 100L, "기본형", null).getOptionJson()).isNull();
        }
    }

    @Nested
    @DisplayName("Warehouse · SalesChannel")
    class Others {

        @Test
        @DisplayName("창고 생성")
        void warehouse() {
            Warehouse warehouse = Warehouse.create("W1", 1L, "완성차 창고");

            assertThat(warehouse.getWarehouseCode()).isEqualTo("W1");
            assertThat(warehouse.getPlantId()).isEqualTo(1L);
        }

        @Test
        @DisplayName("창고는 공장 없이도 등록된다")
        void warehouseWithoutPlant() {
            assertThat(Warehouse.create("W1", null, "외부 창고").getPlantId()).isNull();
        }

        @Test
        @DisplayName("판매채널 생성")
        void salesChannel() {
            SalesChannel channel = SalesChannel.create("C1", "국내", "KR");

            assertThat(channel.getChannelCode()).isEqualTo("C1");
            assertThat(channel.getRegion()).isEqualTo("KR");
        }

        @Test
        @DisplayName("코드와 이름 공백은 다듬는다")
        void trims() {
            assertThat(SalesChannel.create("  C1  ", "  국내  ", null).getChannelCode())
                    .isEqualTo("C1");
            assertThat(Warehouse.create("  W1  ", null, "  창고  ").getName())
                    .isEqualTo("창고");
        }

        @Test
        @DisplayName("코드가 비면 전부 거부한다")
        void requiresCode() {
            assertThatThrownBy(() -> Warehouse.create(" ", null, "창고"))
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> SalesChannel.create(" ", "국내", null))
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> Variant.create(" ", 1L, "이름", null))
                    .isInstanceOf(BusinessException.class);
        }
    }
}
