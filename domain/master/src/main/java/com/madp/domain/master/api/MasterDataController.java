package com.madp.domain.master.api;

import com.madp.common.web.response.ApiResponse;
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
import com.madp.domain.master.application.MasterDataService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 단순 마스터 API — API 명세서 1(CM) · 3.1(PP 마스터).
 *
 * <pre>
 *   POST /api/v1/plants           GET /api/v1/plants          ?isActive=
 *   POST /api/v1/lines            GET /api/v1/lines           ?plantId=&isActive=
 *   POST /api/v1/variants         GET /api/v1/variants        ?itemId=&keyword=
 *   POST /api/v1/warehouses       GET /api/v1/warehouses      ?plantId=
 *   POST /api/v1/sales-channels   GET /api/v1/sales-channels
 * </pre>
 *
 * <p>명세서에 정의된 것은 등록·목록조회뿐이다. 단건 조회는 다른 도메인이 참조 검증에
 * 쓰므로 추가했고, <b>수정·삭제는 명세에 없어 만들지 않았다</b> — 필요해지면 그때 명세부터
 * 고친다.
 *
 * <p>다섯 리소스를 한 컨트롤러에 둔 이유는 서비스와 같다. 각 리소스가 두세 개의
 * 얇은 위임뿐이라, 파일을 나누면 라우팅 표를 다섯 군데서 확인해야 한다.
 */
@RestController
@RequestMapping("/api/v1")
public class MasterDataController {

    private final MasterDataService masterDataService;

    public MasterDataController(MasterDataService masterDataService) {
        this.masterDataService = masterDataService;
    }

    // ---------- Plant ----------

    // @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/plants")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<PlantResponse> createPlant(@Valid @RequestBody PlantRequest request) {
        return ApiResponse.ok(masterDataService.createPlant(request));
    }

    @GetMapping("/plants")
    public ApiResponse<List<PlantResponse>> findPlants(
            @RequestParam(required = false) Boolean isActive) {
        return ApiResponse.ok(masterDataService.findPlants(isActive));
    }

    @GetMapping("/plants/{plantId}")
    public ApiResponse<PlantResponse> getPlant(@PathVariable Long plantId) {
        return ApiResponse.ok(masterDataService.getPlant(plantId));
    }

    // ---------- Line ----------

    // @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/lines")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<LineResponse> createLine(@Valid @RequestBody LineRequest request) {
        return ApiResponse.ok(masterDataService.createLine(request));
    }

    @GetMapping("/lines")
    public ApiResponse<List<LineResponse>> findLines(
            @RequestParam(required = false) Long plantId,
            @RequestParam(required = false) Boolean isActive) {
        return ApiResponse.ok(masterDataService.findLines(plantId, isActive));
    }

    @GetMapping("/lines/{lineId}")
    public ApiResponse<LineResponse> getLine(@PathVariable Long lineId) {
        return ApiResponse.ok(masterDataService.getLine(lineId));
    }

    // ---------- Variant ----------

    // @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/variants")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<VariantResponse> createVariant(@Valid @RequestBody VariantRequest request) {
        return ApiResponse.ok(masterDataService.createVariant(request));
    }

    @GetMapping("/variants")
    public ApiResponse<List<VariantResponse>> findVariants(
            @RequestParam(required = false) Long itemId,
            @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(masterDataService.findVariants(itemId, keyword));
    }

    @GetMapping("/variants/{variantId}")
    public ApiResponse<VariantResponse> getVariant(@PathVariable Long variantId) {
        return ApiResponse.ok(masterDataService.getVariant(variantId));
    }

    // ---------- Warehouse ----------

    // @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/warehouses")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<WarehouseResponse> createWarehouse(
            @Valid @RequestBody WarehouseRequest request) {
        return ApiResponse.ok(masterDataService.createWarehouse(request));
    }

    @GetMapping("/warehouses")
    public ApiResponse<List<WarehouseResponse>> findWarehouses(
            @RequestParam(required = false) Long plantId) {
        return ApiResponse.ok(masterDataService.findWarehouses(plantId));
    }

    @GetMapping("/warehouses/{warehouseId}")
    public ApiResponse<WarehouseResponse> getWarehouse(@PathVariable Long warehouseId) {
        return ApiResponse.ok(masterDataService.getWarehouse(warehouseId));
    }

    // ---------- SalesChannel ----------

    // @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/sales-channels")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<SalesChannelResponse> createSalesChannel(
            @Valid @RequestBody SalesChannelRequest request) {
        return ApiResponse.ok(masterDataService.createSalesChannel(request));
    }

    @GetMapping("/sales-channels")
    public ApiResponse<List<SalesChannelResponse>> findSalesChannels() {
        return ApiResponse.ok(masterDataService.findSalesChannels());
    }

    @GetMapping("/sales-channels/{channelId}")
    public ApiResponse<SalesChannelResponse> getSalesChannel(@PathVariable Long channelId) {
        return ApiResponse.ok(masterDataService.getSalesChannel(channelId));
    }
}
