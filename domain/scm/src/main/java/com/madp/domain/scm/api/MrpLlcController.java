package com.madp.domain.scm.api;

import com.madp.common.web.response.ApiResponse;
import com.madp.domain.scm.application.LlcRecalculationService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Low-Level Code API — API 명세서 4.3.
 *
 * <pre>
 *   POST /api/v1/mrp/llc/recalculate   LLC 강제 재계산   ADMIN
 *   GET  /api/v1/mrp/llc/status        재계산 필요 여부   ADMIN
 * </pre>
 *
 * <p>평소에는 MRP 배치가 시작할 때 알아서 재계산한다. 이 API는 배치를 돌리지 않고
 * 기준정보만 정리하고 싶을 때, 또는 LLC 값 자체를 확인하고 싶을 때 쓴다.
 */
@RestController
@RequestMapping("/api/v1/mrp/llc")
public class MrpLlcController {

    private final LlcRecalculationService llcRecalculationService;

    public MrpLlcController(LlcRecalculationService llcRecalculationService) {
        this.llcRecalculationService = llcRecalculationService;
    }

    /**
     * 전량 재계산. 순환 BOM이면 422 + ERR_SC_020.
     *
     * <p>동기 처리다. 품목 10만 규모에서도 그래프 순회는 O(V+E)라 배치로 뺄 만큼
     * 오래 걸리지 않는다 — 오래 걸리는 것은 MRP 계산이지 LLC가 아니다.
     */
    // @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/recalculate")
    @ResponseStatus(HttpStatus.OK)
    public ApiResponse<LlcRecalculationService.RecalculationResult> recalculate() {
        return ApiResponse.ok(llcRecalculationService.recalculate());
    }

    // @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("needsRecalculation", llcRecalculationService.needsRecalculation());
        return ApiResponse.ok(body);
    }
}
