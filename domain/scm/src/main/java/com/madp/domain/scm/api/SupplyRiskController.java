package com.madp.domain.scm.api;

import com.madp.common.web.response.ApiResponse;
import com.madp.common.web.response.PageResponse;
import com.madp.domain.scm.api.dto.SupplyRiskDtos.SupplyRiskLineResponse;
import com.madp.domain.scm.api.dto.SupplyRiskDtos.SupplyRiskSummaryResponse;
import com.madp.domain.scm.application.SupplyRiskService;
import com.madp.domain.scm.domain.vo.RiskLevel;
import com.madp.domain.scm.domain.vo.SupplyRiskSearchCondition;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;

/**
 * 자재 위험도 API — API 명세서 4.4.
 *
 * <pre>
 *   GET /api/v1/supply-risks           위험도 목록   ALL   ?riskLevel=&itemId=&from=&to=&page=&size=
 *   GET /api/v1/supply-risks/{itemId}  부품별 상세   ALL   ?from=&to=
 * </pre>
 *
 * <p><b>위험도는 저장된 값이 아니라 오늘 기준으로 다시 낸 값이다.</b> 응답에 계산 시점의
 * 판정({@code recordedRisk})도 함께 실어 둘이 갈라진 건을 짚을 수 있게 한다.
 *
 * <p>회차를 지정하지 않으면 <b>가장 최근에 끝난 회차</b>를 본다. 회차를 컨트롤러에서
 * 먼저 확정하는 이유는 상세 조회의 캐시 키에 들어가야 하기 때문이다 — "최신"이라는
 * 키는 시간이 지나면 다른 데이터를 가리킨다.
 */
@RestController
@RequestMapping("/api/v1/supply-risks")
public class SupplyRiskController {

    private static final int DEFAULT_PAGE_SIZE = 20;

    private final SupplyRiskService supplyRiskService;
    private final Clock clock;

    public SupplyRiskController(SupplyRiskService supplyRiskService, Clock clock) {
        this.supplyRiskService = supplyRiskService;
        this.clock = clock;
    }

    @GetMapping
    public ApiResponse<PageResponse<SupplyRiskLineResponse>> search(
            @RequestParam(required = false) Long mrpPlanId,
            @RequestParam(required = false) Long itemId,
            @RequestParam(required = false) String itemType,
            @RequestParam(required = false) RiskLevel riskLevel,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {

        SupplyRiskSearchCondition condition = new SupplyRiskSearchCondition(
                mrpPlanId, itemId, itemType, riskLevel, from, to);

        LocalDate today = LocalDate.now(clock);
        return ApiResponse.ok(supplyRiskService.search(condition, page, size)
                .map(line -> SupplyRiskLineResponse.from(line, today)));
    }

    @GetMapping("/{itemId}")
    public ApiResponse<SupplyRiskSummaryResponse> findByItem(
            @PathVariable Long itemId,
            @RequestParam(required = false) Long mrpPlanId,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

        Long resolved = mrpPlanId != null ? mrpPlanId : supplyRiskService.latestFinishedPlanId();
        LocalDate today = LocalDate.now(clock);

        return ApiResponse.ok(SupplyRiskSummaryResponse.from(
                supplyRiskService.findByItem(resolved, itemId, from, to), resolved, today));
    }
}
