package com.madp.domain.master.application;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.domain.master.api.dto.MasterDtos.LineRequest;
import com.madp.domain.master.api.dto.MasterDtos.LineResponse;
import com.madp.domain.master.api.dto.MasterDtos.PlantRequest;
import com.madp.domain.master.api.dto.MasterDtos.PlantResponse;
import com.madp.domain.master.api.dto.MasterDtos.SalesChannelRequest;
import com.madp.domain.master.api.dto.MasterDtos.SalesChannelResponse;
import com.madp.domain.master.api.dto.MasterDtos.VariantRequest;
import com.madp.domain.master.api.dto.MasterDtos.VariantResponse;
import com.madp.domain.master.api.dto.MasterDtos.WarehouseRequest;
import com.madp.domain.master.api.dto.MasterDtos.WarehouseResponse;
import com.madp.domain.master.domain.entity.Line;
import com.madp.domain.master.domain.entity.Plant;
import com.madp.domain.master.domain.entity.SalesChannel;
import com.madp.domain.master.domain.entity.Variant;
import com.madp.domain.master.domain.entity.Warehouse;
import com.madp.domain.master.domain.repository.ItemRepository;
import com.madp.domain.master.domain.repository.MasterRepositories;
import com.madp.domain.master.infrastructure.outbox.MasterEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * 단순 마스터 5종의 UseCase — Plant · Line · Variant · Warehouse · SalesChannel.
 *
 * <p>도메인 서비스가 없는 순수 CRUD라 서비스 하나로 묶는다. 다섯 개로 나누면 같은 모양의
 * 클래스가 다섯 벌 생기고, 각각이 하는 일은 "코드 중복 확인 → 저장"뿐이다.
 *
 * <p>공통 패턴은 셋이다.
 * <ul>
 *   <li>등록 — 코드 중복 확인(409) 후 저장</li>
 *   <li>단건 조회 — 없으면 404</li>
 *   <li>목록 조회 — null 조건은 무시</li>
 * </ul>
 *
 * <p><b>참조 무결성은 확인한다.</b> Line은 Plant를, Variant는 Item을 참조하는데
 * 스키마 간 FK가 없으므로 DB가 막아주지 않는다. 존재하지 않는 ID로 등록되면 나중에
 * 조회가 조용히 비어버리므로 여기서 막는다.
 */
@Service
@Transactional(readOnly = true)
public class MasterDataService {

    private final MasterRepositories.Plants plants;
    private final MasterRepositories.Lines lines;
    private final MasterRepositories.Variants variants;
    private final MasterRepositories.Warehouses warehouses;
    private final MasterRepositories.SalesChannels channels;
    private final ItemRepository items;
    private final VariantOptions variantOptions;
    private final MasterEventPublisher eventPublisher;
    private final Clock clock;

    public MasterDataService(MasterRepositories.Plants plants,
                             MasterRepositories.Lines lines,
                             MasterRepositories.Variants variants,
                             MasterRepositories.Warehouses warehouses,
                             MasterRepositories.SalesChannels channels,
                             ItemRepository items,
                             VariantOptions variantOptions,
                             MasterEventPublisher eventPublisher,
                             Clock clock) {
        this.plants = plants;
        this.lines = lines;
        this.variants = variants;
        this.warehouses = warehouses;
        this.channels = channels;
        this.items = items;
        this.variantOptions = variantOptions;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    // ---------- Plant ----------

    /**
     * @throws BusinessException 공장 코드 중복 (ERR_PP_002)
     */
    @Transactional
    public PlantResponse createPlant(PlantRequest request) {
        if (plants.existsByPlantCode(request.plantCode())) {
            throw duplicate(ErrorCode.ERR_PP_002, "plantCode", request.plantCode());
        }
        Plant plant = Plant.create(request.plantCode(), request.name(), request.timezone());
        return PlantResponse.from(plants.save(plant));
    }

    public List<PlantResponse> findPlants(Boolean active) {
        return plants.findAll(active).stream().map(PlantResponse::from).toList();
    }

    public PlantResponse getPlant(Long plantId) {
        return PlantResponse.from(requirePlant(plantId));
    }

    // ---------- Line ----------

    /**
     * @throws BusinessException 라인 코드 중복 (ERR_PP_002), 공장 없음 (ERR_PP_001),
     *                           생산능력 오류 (ERR_PP_004)
     */
    @Transactional
    public LineResponse createLine(LineRequest request) {
        if (lines.existsByLineCode(request.lineCode())) {
            throw duplicate(ErrorCode.ERR_PP_002, "lineCode", request.lineCode());
        }
        requirePlant(request.plantId());

        Line line = Line.create(request.plantId(), request.lineCode(), request.name(),
                request.dailyCapacity(), request.setupGroup());
        Line saved = lines.save(line);
        // production Read-Model용 스냅샷 (MSA ③ 이후). 라인은 CAPA 검증의 기준이다
        eventPublisher.publish(MasterSnapshots.line(saved, Instant.now(clock)));
        return LineResponse.from(saved);
    }

    public List<LineResponse> findLines(Long plantId, Boolean active) {
        return lines.findAll(plantId, active).stream().map(LineResponse::from).toList();
    }

    public LineResponse getLine(Long lineId) {
        return LineResponse.from(lines.findById(lineId)
                .orElseThrow(() -> notFound(ErrorCode.ERR_PP_003, "lineId", lineId)));
    }

    // ---------- Variant ----------

    /**
     * @throws BusinessException 사양 코드 중복 (ERR_CM_002), 품목 없음 (ERR_SC_001)
     */
    @Transactional
    public VariantResponse createVariant(VariantRequest request) {
        if (variants.existsByVariantCode(request.variantCode())) {
            throw duplicate(ErrorCode.ERR_CM_002, "variantCode", request.variantCode());
        }
        if (items.findById(request.itemId()).isEmpty()) {
            throw notFound(ErrorCode.ERR_SC_001, "itemId", request.itemId());
        }

        Variant variant = Variant.create(request.variantCode(), request.itemId(),
                request.name(), variantOptions.serialize(request.options()));
        return toResponse(variants.save(variant));
    }

    public List<VariantResponse> findVariants(Long itemId, String keyword) {
        return variants.findAll(itemId, keyword).stream().map(this::toResponse).toList();
    }

    public VariantResponse getVariant(Long variantId) {
        return toResponse(variants.findById(variantId)
                .orElseThrow(() -> notFound(ErrorCode.ERR_CM_001, "variantId", variantId)));
    }

    // ---------- Warehouse ----------

    /**
     * @throws BusinessException 창고 코드 중복 (ERR_CM_004), 공장 없음 (ERR_PP_001)
     */
    @Transactional
    public WarehouseResponse createWarehouse(WarehouseRequest request) {
        if (warehouses.existsByWarehouseCode(request.warehouseCode())) {
            throw duplicate(ErrorCode.ERR_CM_004, "warehouseCode", request.warehouseCode());
        }
        if (request.plantId() != null) {
            requirePlant(request.plantId());
        }
        Warehouse warehouse = Warehouse.create(
                request.warehouseCode(), request.plantId(), request.name());
        return WarehouseResponse.from(warehouses.save(warehouse));
    }

    public List<WarehouseResponse> findWarehouses(Long plantId) {
        return warehouses.findAll(plantId).stream().map(WarehouseResponse::from).toList();
    }

    public WarehouseResponse getWarehouse(Long warehouseId) {
        return WarehouseResponse.from(warehouses.findById(warehouseId)
                .orElseThrow(() -> notFound(ErrorCode.ERR_CM_003, "warehouseId", warehouseId)));
    }

    // ---------- SalesChannel ----------

    /**
     * @throws BusinessException 채널 코드 중복 (ERR_CM_002 대역이 아닌 ERR_SYS_005 아님 — 아래 참조)
     */
    @Transactional
    public SalesChannelResponse createSalesChannel(SalesChannelRequest request) {
        if (channels.existsByChannelCode(request.channelCode())) {
            // 판매채널 코드 중복 전용 코드가 문서에 없다. 가장 가까운 CM 중복 코드를 쓰되
            // detail에 field를 실어 어느 마스터인지 구분되게 한다.
            throw duplicate(ErrorCode.ERR_CM_002, "channelCode", request.channelCode());
        }
        SalesChannel channel = SalesChannel.create(
                request.channelCode(), request.name(), request.region());
        return SalesChannelResponse.from(channels.save(channel));
    }

    public List<SalesChannelResponse> findSalesChannels() {
        return channels.findAll().stream().map(SalesChannelResponse::from).toList();
    }

    public SalesChannelResponse getSalesChannel(Long channelId) {
        return SalesChannelResponse.from(channels.findById(channelId)
                .orElseThrow(() -> notFound(ErrorCode.ERR_CM_005, "channelId", channelId)));
    }

    // ---------- 공통 ----------

    private Plant requirePlant(Long plantId) {
        return plants.findById(plantId)
                .orElseThrow(() -> notFound(ErrorCode.ERR_PP_001, "plantId", plantId));
    }

    private VariantResponse toResponse(Variant variant) {
        return VariantResponse.from(variant, variantOptions.deserialize(variant.getOptionJson()));
    }

    private static BusinessException duplicate(ErrorCode code, String field, String value) {
        return new BusinessException(code).onField(field).with(field, value);
    }

    private static BusinessException notFound(ErrorCode code, String field, Object value) {
        return new BusinessException(code).with(field, value);
    }
}
