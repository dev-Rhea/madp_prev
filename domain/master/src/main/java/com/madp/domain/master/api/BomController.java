package com.madp.domain.master.api;

import com.madp.common.web.response.ApiResponse;
import com.madp.domain.master.api.dto.BomComponentResponse;
import com.madp.domain.master.api.dto.BomRegisterRequest;
import com.madp.domain.master.api.dto.BomTreeResponse;
import com.madp.domain.master.application.BomExplosionService;
import com.madp.domain.master.application.BomService;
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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * BOM API — API 명세서 4.1.
 *
 * <pre>
 *   POST /api/v1/boms                       BOM 등록 (순환검증)   ADMIN
 *   GET  /api/v1/boms/{itemId}              직속 구성 조회        ALL
 *   GET  /api/v1/boms/{itemId}/explode      정전개                ALL   ?maxLevel=
 *   GET  /api/v1/boms/{itemId}/where-used   역전개                ALL   ?maxLevel=
 *   POST /api/v1/boms/{itemId}/validate     순환참조 검증         ADMIN
 * </pre>
 */
@RestController
@RequestMapping("/api/v1/boms")
public class BomController {

    private final BomService bomService;
    private final BomExplosionService explosionService;

    public BomController(BomService bomService, BomExplosionService explosionService) {
        this.bomService = bomService;
        this.explosionService = explosionService;
    }

    // @PreAuthorize("hasRole('ADMIN')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Map<String, Object>> register(@Valid @RequestBody BomRegisterRequest request) {
        int registered = bomService.register(request);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("parentItemId", request.parentItemId());
        body.put("registeredCount", registered);
        return ApiResponse.ok(body);
    }

    @GetMapping("/{itemId}")
    public ApiResponse<List<BomComponentResponse>> components(@PathVariable long itemId) {
        return ApiResponse.ok(explosionService.findComponents(itemId).stream()
                .map(BomComponentResponse::from)
                .toList());
    }

    @GetMapping("/{itemId}/explode")
    public ApiResponse<BomTreeResponse> explode(@PathVariable long itemId,
                                                @RequestParam(required = false) Integer maxLevel) {
        return ApiResponse.ok(explosionService.explode(itemId, maxLevel));
    }

    @GetMapping("/{itemId}/where-used")
    public ApiResponse<BomTreeResponse> whereUsed(@PathVariable long itemId,
                                                  @RequestParam(required = false) Integer maxLevel) {
        return ApiResponse.ok(explosionService.whereUsed(itemId, maxLevel));
    }

    // @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/{itemId}/validate")
    public ApiResponse<Map<String, Object>> validate(@PathVariable long itemId) {
        bomService.validateNoCycle(itemId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("itemId", itemId);
        body.put("valid", true);
        return ApiResponse.ok(body);
    }
}
