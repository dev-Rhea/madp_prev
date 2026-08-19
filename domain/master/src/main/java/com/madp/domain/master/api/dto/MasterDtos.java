package com.madp.domain.master.api.dto;

import com.madp.domain.master.domain.entity.Line;
import com.madp.domain.master.domain.entity.Plant;
import com.madp.domain.master.domain.entity.SalesChannel;
import com.madp.domain.master.domain.entity.Variant;
import com.madp.domain.master.domain.entity.Warehouse;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/**
 * 단순 마스터 5종의 요청·응답 DTO.
 *
 * <p>엔티티당 요청 1 + 응답 1이면 파일이 열 개가 된다. 필드 몇 개짜리 레코드들이라
 * 한 파일에 모아 계약을 나란히 보이게 둔다. 필드가 늘어 파일이 길어지면 그때 쪼갠다.
 */
public final class MasterDtos {

    private MasterDtos() {
    }

    // ---------- Plant ----------

    public record PlantRequest(
            @NotBlank @Size(max = 50) String plantCode,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 50) String timezone) {
    }

    public record PlantResponse(Long plantId, String plantCode, String name,
                                String timezone, boolean active) {

        public static PlantResponse from(Plant plant) {
            return new PlantResponse(plant.getId(), plant.getPlantCode(), plant.getName(),
                    plant.getTimezone(), plant.isActive());
        }
    }

    // ---------- Line ----------

    public record LineRequest(
            @NotNull Long plantId,
            @NotBlank @Size(max = 50) String lineCode,
            @NotBlank @Size(max = 200) String name,
            @Positive BigDecimal dailyCapacity,
            @Size(max = 50) String setupGroup) {
    }

    public record LineResponse(Long lineId, Long plantId, String lineCode, String name,
                               BigDecimal dailyCapacity, String setupGroup, boolean active) {

        public static LineResponse from(Line line) {
            return new LineResponse(line.getId(), line.getPlantId(), line.getLineCode(),
                    line.getName(), line.getDailyCapacity(), line.getSetupGroup(), line.isActive());
        }
    }

    // ---------- Variant ----------

    /**
     * @param options 옵션 목록. 저장 시 JSON 배열 문자열로 직렬화된다
     */
    public record VariantRequest(
            @NotBlank @Size(max = 50) String variantCode,
            @NotNull Long itemId,
            @NotBlank @Size(max = 200) String name,
            List<String> options) {
    }

    public record VariantResponse(Long variantId, String variantCode, Long itemId,
                                  String name, List<String> options) {

        public static VariantResponse from(Variant variant, List<String> options) {
            return new VariantResponse(variant.getId(), variant.getVariantCode(),
                    variant.getItemId(), variant.getName(), options);
        }
    }

    // ---------- Warehouse ----------

    public record WarehouseRequest(
            @NotBlank @Size(max = 50) String warehouseCode,
            @NotBlank @Size(max = 200) String name,
            Long plantId) {
    }

    public record WarehouseResponse(Long warehouseId, String warehouseCode,
                                    Long plantId, String name) {

        public static WarehouseResponse from(Warehouse warehouse) {
            return new WarehouseResponse(warehouse.getId(), warehouse.getWarehouseCode(),
                    warehouse.getPlantId(), warehouse.getName());
        }
    }

    // ---------- SalesChannel ----------

    public record SalesChannelRequest(
            @NotBlank @Size(max = 50) String channelCode,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 50) String region) {
    }

    public record SalesChannelResponse(Long channelId, String channelCode,
                                       String name, String region) {

        public static SalesChannelResponse from(SalesChannel channel) {
            return new SalesChannelResponse(channel.getId(), channel.getChannelCode(),
                    channel.getName(), channel.getRegion());
        }
    }
}
