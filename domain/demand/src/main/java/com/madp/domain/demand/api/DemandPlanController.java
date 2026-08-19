package com.madp.domain.demand.api;

import com.madp.common.web.response.ApiResponse;
import com.madp.common.web.response.PageResponse;
import com.madp.domain.demand.api.dto.DemandPlanDtos.DemandPlanCreateRequest;
import com.madp.domain.demand.api.dto.DemandPlanDtos.DemandPlanResponse;
import com.madp.domain.demand.api.dto.DemandPlanDtos.DemandPlanUpdateRequest;
import com.madp.domain.demand.application.DemandPlanService;
import com.madp.domain.demand.domain.entity.DemandPlanStatus;
import com.madp.domain.demand.domain.vo.DemandPlanSearchCondition;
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

import java.time.YearMonth;

/**
 * 수요계획 API — API 명세서 2(DM).
 *
 * <pre>
 *   POST   /api/v1/demand-plans              등록            PLANNER
 *   PUT    /api/v1/demand-plans/{id}         수정 (DRAFT만)   PLANNER
 *   DELETE /api/v1/demand-plans/{id}         삭제 (DRAFT만)   PLANNER
 *   POST   /api/v1/demand-plans/{id}/confirm 확정            PLANNER
 *   GET    /api/v1/demand-plans              목록 (Querydsl)  ALL
 *   GET    /api/v1/demand-plans/{id}         단건            ALL
 * </pre>
 *
 * <p>상태 전이는 별도 엔드포인트다 — {@code PUT /{id}}로 status를 바꾸지 않고
 * {@code /confirm}으로 분리한다. 명세서 10장 설계 원칙.
 */
@RestController
@RequestMapping("/api/v1/demand-plans")
public class DemandPlanController {

    private final DemandPlanService demandPlanService;

    public DemandPlanController(DemandPlanService demandPlanService) {
        this.demandPlanService = demandPlanService;
    }

    // @PreAuthorize("hasRole('PLANNER')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<DemandPlanResponse> create(
            @Valid @RequestBody DemandPlanCreateRequest request) {
        return ApiResponse.ok(demandPlanService.create(request));
    }

    // @PreAuthorize("hasRole('PLANNER')")
    @PutMapping("/{demandPlanId}")
    public ApiResponse<DemandPlanResponse> update(
            @PathVariable Long demandPlanId,
            @Valid @RequestBody DemandPlanUpdateRequest request) {
        return ApiResponse.ok(demandPlanService.update(demandPlanId, request));
    }

    // @PreAuthorize("hasRole('PLANNER')")
    @DeleteMapping("/{demandPlanId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ApiResponse<Void> delete(@PathVariable Long demandPlanId) {
        demandPlanService.delete(demandPlanId);
        return ApiResponse.ok();
    }

    // @PreAuthorize("hasRole('PLANNER')")
    @PostMapping("/{demandPlanId}/confirm")
    public ApiResponse<DemandPlanResponse> confirm(@PathVariable Long demandPlanId) {
        return ApiResponse.ok(demandPlanService.confirm(demandPlanId));
    }

    @GetMapping
    public ApiResponse<PageResponse<DemandPlanResponse>> search(
            @RequestParam(required = false) Long salesChannelId,
            @RequestParam(required = false) Long itemId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth yearMonth,
            @RequestParam(required = false) DemandPlanStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        DemandPlanSearchCondition condition =
                new DemandPlanSearchCondition(salesChannelId, itemId, yearMonth, status);
        return ApiResponse.ok(demandPlanService.search(condition, page, size));
    }

    @GetMapping("/{demandPlanId}")
    public ApiResponse<DemandPlanResponse> get(@PathVariable Long demandPlanId) {
        return ApiResponse.ok(demandPlanService.get(demandPlanId));
    }
}
