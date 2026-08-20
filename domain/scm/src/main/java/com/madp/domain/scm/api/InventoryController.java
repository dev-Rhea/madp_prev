package com.madp.domain.scm.api;

import com.madp.common.web.response.ApiResponse;
import com.madp.common.web.response.PageResponse;
import com.madp.domain.scm.api.dto.ScmDtos.InventoryResponse;
import com.madp.domain.scm.application.InventoryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 재고 API — API 명세서 4.2.
 *
 * <pre>
 *   GET /api/v1/inventories   재고 조회   ALL   ?warehouseId=&itemId=&belowSafety=&page=&size=
 * </pre>
 *
 * <p>수동 조정(PATCH)은 9월이다. 8월에는 조회만 한다.
 */
@RestController
@RequestMapping("/api/v1/inventories")
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @GetMapping
    public ApiResponse<PageResponse<InventoryResponse>> search(
            @RequestParam(required = false) Long warehouseId,
            @RequestParam(required = false) Long itemId,
            @RequestParam(defaultValue = "false") boolean belowSafety,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        return ApiResponse.ok(
                inventoryService.search(warehouseId, itemId, belowSafety, page, size));
    }
}
