package com.madp.domain.scm.api;

import com.madp.common.web.response.ApiResponse;
import com.madp.domain.scm.api.dto.ScmDtos.ScheduledReceiptRequest;
import com.madp.domain.scm.api.dto.ScmDtos.ScheduledReceiptResponse;
import com.madp.domain.scm.application.InventoryService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 입고예정 API — API 명세서 4.2.
 *
 * <pre>
 *   POST /api/v1/scheduled-receipts   등록   PLANNER
 *   GET  /api/v1/scheduled-receipts   조회   ALL   ?itemId=&from=&to=
 * </pre>
 *
 * <p>8월에는 이 API로 MRP 입력을 수동으로 채운다. 구매 모듈(PR/PO)이 9월이라
 * 실제 발주에서 자동 생성되지 않는다.
 */
@RestController
@RequestMapping("/api/v1/scheduled-receipts")
public class ScheduledReceiptController {

    private final InventoryService inventoryService;

    public ScheduledReceiptController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    // @PreAuthorize("hasRole('PLANNER')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ScheduledReceiptResponse> create(
            @Valid @RequestBody ScheduledReceiptRequest request) {
        return ApiResponse.ok(inventoryService.createScheduledReceipt(request));
    }

    @GetMapping
    public ApiResponse<List<ScheduledReceiptResponse>> search(
            @RequestParam(required = false) Long itemId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

        return ApiResponse.ok(inventoryService.searchScheduledReceipts(itemId, from, to));
    }
}
