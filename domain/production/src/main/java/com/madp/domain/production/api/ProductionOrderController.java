package com.madp.domain.production.api;

import com.madp.common.web.response.ApiResponse;
import com.madp.common.web.response.CursorResponse;
import com.madp.domain.production.api.dto.ProductionOrderDtos.ChangeStatusRequest;
import com.madp.domain.production.api.dto.ProductionOrderDtos.GenerateRequest;
import com.madp.domain.production.api.dto.ProductionOrderDtos.GenerateResponse;
import com.madp.domain.production.api.dto.ProductionOrderDtos.ProductionOrderResponse;
import com.madp.domain.production.api.dto.ProductionOrderDtos.ResequenceRequest;
import com.madp.domain.production.application.ProductionOrderService;
import com.madp.domain.production.application.ProductionSequenceService;
import com.madp.domain.production.domain.entity.ProductionOrderStatus;
import com.madp.domain.production.domain.vo.ProductionOrderSearchCondition;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 생산순서 API — API 명세서 3.3.
 *
 * <pre>
 *   GET   /api/v1/production-orders               목록      ALL      ?plantId=&amp;lineId=&amp;planDate=&amp;cursor=&amp;size=
 *   GET   /api/v1/production-orders/{id}          단건      ALL
 *   PATCH /api/v1/production-orders/{id}/sequence 순번 변경  PLANNER
 *   PATCH /api/v1/production-orders/{id}/status   상태 변경  PLANNER
 *   POST  /api/v1/production-orders/generate      순서 생성  ADMIN
 * </pre>
 *
 * <p><b>목록은 처음부터 커서 페이징이다.</b> 라인 담당자가 하루치를 앞에서부터 훑는
 * 화면이라 순차 접근이 기본이고, offset은 뒤로 갈수록 앞 행을 실제로 읽고 버린다.
 * offset으로 만들어 뒀다가 나중에 바꿀 이유가 없다.
 *
 * <p><b>순번·상태 변경은 PATCH다.</b> 상태 전이를 {@code PUT}으로 처리하면 전체 교체와
 * 구분되지 않고, 어떤 필드가 전이를 일으키는지 계약에 드러나지 않는다.
 *
 * <p>인증은 9월이다. 권한 표기는 명세서 기준이며 {@code @PreAuthorize}는 그때 붙는다.
 */
@RestController
@RequestMapping("/api/v1/production-orders")
public class ProductionOrderController {

    private static final int DEFAULT_PAGE_SIZE = 100;

    private final ProductionOrderService orderService;
    private final ProductionSequenceService sequenceService;

    public ProductionOrderController(ProductionOrderService orderService,
                                     ProductionSequenceService sequenceService) {
        this.orderService = orderService;
        this.sequenceService = sequenceService;
    }

    @GetMapping
    public ApiResponse<CursorResponse<ProductionOrderResponse>> search(
            @RequestParam(required = false) Long plantId,
            @RequestParam(required = false) Long lineId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate planDate,
            @RequestParam(required = false) ProductionOrderStatus status,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {

        ProductionOrderSearchCondition condition =
                new ProductionOrderSearchCondition(plantId, lineId, planDate, status);

        return ApiResponse.ok(orderService.search(condition, cursor, size)
                .map(ProductionOrderResponse::from));
    }

    @GetMapping("/{productionOrderId}")
    public ApiResponse<ProductionOrderResponse> findById(
            @PathVariable Long productionOrderId) {

        return ApiResponse.ok(ProductionOrderResponse.from(
                orderService.findById(productionOrderId)));
    }

    /**
     * 순번 변경. <b>인접 두 항목의 순번만 넘긴다.</b>
     *
     * <p>전체 목록을 다시 보내지 않는 것이 간격 채번을 쓰는 이유다 — 서버는 그 사이의
     * 중간값 하나를 계산해 한 행만 고친다.
     */
    @PatchMapping("/{productionOrderId}/sequence")
    public ApiResponse<ProductionOrderResponse> resequence(
            @PathVariable Long productionOrderId,
            @Valid @RequestBody ResequenceRequest request) {

        return ApiResponse.ok(ProductionOrderResponse.from(
                orderService.resequence(productionOrderId, request.previousSequenceNo(),
                        request.nextSequenceNo(), request.version())));
    }

    @PatchMapping("/{productionOrderId}/status")
    public ApiResponse<ProductionOrderResponse> changeStatus(
            @PathVariable Long productionOrderId,
            @Valid @RequestBody ChangeStatusRequest request) {

        return ApiResponse.ok(ProductionOrderResponse.from(
                orderService.changeStatus(productionOrderId, request.status(),
                        request.version())));
    }

    /**
     * 순서 생성 수동 실행. 배치가 매일 02:00에 하는 것과 같은 일이다.
     *
     * <p>MRP와 달리 <b>동기 응답</b>인 이유는 하루치 라인 큐가 수백 건 규모라 응답
     * 시간 안에 끝나기 때문이다. 202로 접수만 하고 조회 수단을 따로 두는 것은
     * 이 규모에서는 과하다.
     */
    @PostMapping("/generate")
    public ApiResponse<GenerateResponse> generate(@Valid @RequestBody GenerateRequest request) {
        return ApiResponse.ok(GenerateResponse.from(
                sequenceService.generate(request.plantId(), request.planDate())));
    }
}
