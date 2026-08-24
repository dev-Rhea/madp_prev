package com.madp.domain.scm.api;

import com.madp.common.web.response.ApiResponse;
import com.madp.common.web.response.CursorResponse;
import com.madp.domain.scm.api.dto.MrpDtos.MrpExceptionResponse;
import com.madp.domain.scm.api.dto.MrpDtos.MrpExecutionResponse;
import com.madp.domain.scm.api.dto.MrpDtos.MrpResultDetail;
import com.madp.domain.scm.api.dto.MrpDtos.MrpResultSummary;
import com.madp.domain.scm.api.dto.MrpDtos.PeggingResponse;
import com.madp.domain.scm.application.MrpResultQueryService;
import com.madp.domain.scm.domain.entity.MrpPlanStatus;
import com.madp.domain.scm.domain.vo.MrpExecutionSearchCondition;
import com.madp.domain.scm.domain.vo.MrpResultSearchCondition;
import com.madp.domain.scm.domain.vo.MrpSeverity;
import com.madp.domain.scm.domain.vo.OrderType;
import com.madp.domain.scm.domain.vo.RiskLevel;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * MRP 결과 조회 API — API 명세서 4.3.
 *
 * <pre>
 *   GET /api/v1/mrp/results               결과 목록   ALL   ?mrpPlanId=&itemType=&from=&to=&cursor=&size=
 *   GET /api/v1/mrp/results/{id}          결과 상세   ALL
 *   GET /api/v1/mrp/results/{id}/pegging  Pegging    ALL
 *   GET /api/v1/mrp/exceptions            예외 목록   ALL   ?mrpPlanId=&severity=
 *   GET /api/v1/mrp/executions            실행 이력   ADMIN ?from=&to=&status=
 * </pre>
 *
 * <p><b>목록만 커서 페이징이다.</b> 결과는 품목 수 × 소요일 수만큼 나오는 유일한 대량
 * 목록이고, 나머지는 한 회차 안의 제한된 집합이다.
 *
 * <p>{@code POST /mrp/run}은 여기 없다. 명세서상 202 + Job ID를 돌려주는 비동기 실행인데
 * 지금 오케스트레이터는 동기라, 배치를 붙이는 8/26에 함께 만든다. 지금 202를 반환하면
 * 실제로는 끝난 작업을 "접수했다"고 말하는 셈이다.
 *
 * <p>인증은 9월이다. 권한 표기는 명세서 기준이며 {@code @PreAuthorize}는 그때 붙는다.
 */
@RestController
@RequestMapping("/api/v1/mrp")
public class MrpResultController {

    private static final int DEFAULT_PAGE_SIZE = 100;

    private final MrpResultQueryService queryService;

    public MrpResultController(MrpResultQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/results")
    public ApiResponse<CursorResponse<MrpResultSummary>> searchResults(
            @RequestParam(required = false) Long mrpPlanId,
            @RequestParam(required = false) String itemType,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) RiskLevel riskLevel,
            @RequestParam(required = false) OrderType orderType,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {

        MrpResultSearchCondition condition = new MrpResultSearchCondition(
                mrpPlanId, itemType, from, to, riskLevel, orderType);

        return ApiResponse.ok(queryService.searchResults(condition, cursor, size));
    }

    @GetMapping("/results/{mrpResultId}")
    public ApiResponse<MrpResultDetail> findResult(@PathVariable Long mrpResultId) {
        return ApiResponse.ok(queryService.findResult(mrpResultId));
    }

    @GetMapping("/results/{mrpResultId}/pegging")
    public ApiResponse<PeggingResponse> findPegging(@PathVariable Long mrpResultId) {
        return ApiResponse.ok(queryService.findPegging(mrpResultId));
    }

    @GetMapping("/exceptions")
    public ApiResponse<List<MrpExceptionResponse>> searchExceptions(
            @RequestParam(required = false) Long mrpPlanId,
            @RequestParam(required = false) MrpSeverity severity) {

        return ApiResponse.ok(queryService.searchExceptions(mrpPlanId, severity));
    }

    @GetMapping("/executions")
    public ApiResponse<List<MrpExecutionResponse>> searchExecutions(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) MrpPlanStatus status) {

        return ApiResponse.ok(queryService.searchExecutions(
                new MrpExecutionSearchCondition(from, to, status)));
    }
}
