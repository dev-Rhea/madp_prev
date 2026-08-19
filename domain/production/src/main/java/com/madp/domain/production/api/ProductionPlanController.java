package com.madp.domain.production.api;

import com.madp.common.web.response.ApiResponse;
import com.madp.common.web.response.PageResponse;
import com.madp.domain.production.api.dto.ProductionPlanDtos.PlanExplodeRequest;
import com.madp.domain.production.api.dto.ProductionPlanDtos.ProductionPlanCreateRequest;
import com.madp.domain.production.api.dto.ProductionPlanDtos.ProductionPlanResponse;
import com.madp.domain.production.api.dto.ProductionPlanDtos.ProductionPlanUpdateRequest;
import com.madp.domain.production.application.PlanExplosionService;
import com.madp.domain.production.application.ProductionPlanService;
import com.madp.domain.production.domain.entity.ProductionPlanStatus;
import com.madp.domain.production.domain.vo.ProductionPlanSearchCondition;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 생산계획 API — API 명세서 3.2.
 *
 * <pre>
 *   POST   /api/v1/production-plans              등록 (CAPA 경고)  PLANNER
 *   PUT    /api/v1/production-plans/{id}         수정 (DRAFT만)     PLANNER
 *   DELETE /api/v1/production-plans/{id}         삭제 (DRAFT만)     PLANNER
 *   POST   /api/v1/production-plans/{id}/confirm 확정 → MRP 트리거   PLANNER
 *   POST   /api/v1/production-plans/explode      월 계획 → 일 분배   PLANNER
 *   GET    /api/v1/production-plans              목록              ALL
 *   GET    /api/v1/production-plans/{id}         단건              ALL
 * </pre>
 *
 * <p><b>CAPA 초과는 200/201에 경고로 실어 보낸다.</b> 거부하지 않는 규칙은
 * {@code warnings[]}로 — 명세서 10장 설계 원칙.
 */
@RestController
@RequestMapping("/api/v1/production-plans")
public class ProductionPlanController {

    private final ProductionPlanService productionPlanService;
    private final PlanExplosionService planExplosionService;

    public ProductionPlanController(ProductionPlanService productionPlanService,
                                    PlanExplosionService planExplosionService) {
        this.productionPlanService = productionPlanService;
        this.planExplosionService = planExplosionService;
    }

    // @PreAuthorize("hasRole('PLANNER')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ProductionPlanResponse> create(
            @Valid @RequestBody ProductionPlanCreateRequest request) {
        ProductionPlanService.Registered result = productionPlanService.create(request);
        return ApiResponse.ok(result.plan(), result.warnings());
    }

    // @PreAuthorize("hasRole('PLANNER')")
    @PutMapping("/{productionPlanId}")
    public ApiResponse<ProductionPlanResponse> update(
            @PathVariable Long productionPlanId,
            @Valid @RequestBody ProductionPlanUpdateRequest request) {
        ProductionPlanService.Registered result =
                productionPlanService.update(productionPlanId, request);
        return ApiResponse.ok(result.plan(), result.warnings());
    }

    // @PreAuthorize("hasRole('PLANNER')")
    @DeleteMapping("/{productionPlanId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ApiResponse<Void> delete(@PathVariable Long productionPlanId) {
        productionPlanService.delete(productionPlanId);
        return ApiResponse.ok();
    }

    // @PreAuthorize("hasRole('PLANNER')")
    @PostMapping("/{productionPlanId}/confirm")
    public ApiResponse<ProductionPlanResponse> confirm(@PathVariable Long productionPlanId) {
        return ApiResponse.ok(productionPlanService.confirm(productionPlanId));
    }

    /**
     * 월 확정 수요를 가동일에 분배해 일별 생산계획을 만든다.
     *
     * <p>재실행하면 같은 수요계획으로 만들어진 기존 DRAFT 계획을 교체한다.
     * 확정된 계획이 섞여 있으면 ERR_PP_011로 거부한다.
     */
    // @PreAuthorize("hasRole('PLANNER')")
    @PostMapping("/explode")
    public ApiResponse<PlanExplosionService.ExplosionResult> explode(
            @Valid @RequestBody PlanExplodeRequest request) {
        return ApiResponse.ok(
                planExplosionService.explode(request.plantId(), request.yearMonth()));
    }

    @GetMapping
    public ApiResponse<PageResponse<ProductionPlanResponse>> search(
            @RequestParam(required = false) Long plantId,
            @RequestParam(required = false) Long lineId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) ProductionPlanStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        ProductionPlanSearchCondition condition =
                new ProductionPlanSearchCondition(plantId, lineId, from, to, status);
        return ApiResponse.ok(productionPlanService.search(condition, page, size));
    }

    @GetMapping("/{productionPlanId}")
    public ApiResponse<ProductionPlanResponse> get(@PathVariable Long productionPlanId) {
        return ApiResponse.ok(productionPlanService.get(productionPlanId));
    }
}
