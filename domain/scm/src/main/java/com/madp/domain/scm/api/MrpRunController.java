package com.madp.domain.scm.api;

import com.madp.common.web.response.ApiResponse;
import com.madp.domain.scm.application.MrpJobLauncher;
import com.madp.domain.scm.application.MrpJobLauncher.MrpRunAccepted;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * MRP 실행 API — API 명세서 4.3.
 *
 * <pre>
 *   POST /api/v1/mrp/run   MRP Batch 실행   ADMIN   {productionPlanId, targetFrom, targetTo}
 * </pre>
 *
 * <p><b>202다.</b> 10만 품목 계산이 HTTP 응답 시간 안에 끝날 리 없으므로 접수만 하고
 * 즉시 반환한다. 진행 상황은 {@code GET /batch/jobs/{jobExecutionId}}로 본다.
 *
 * <p>회차 ID를 함께 돌려주는 이유는 <b>결과 조회에 필요한 것이 그쪽</b>이기 때문이다.
 * {@code jobExecutionId}는 실행 이력의 키이고, {@code mrpPlanId}는 계산 결과의 키다.
 */
@RestController
@RequestMapping("/api/v1/mrp")
public class MrpRunController {

    private final MrpJobLauncher jobLauncher;

    public MrpRunController(MrpJobLauncher jobLauncher) {
        this.jobLauncher = jobLauncher;
    }

    @PostMapping("/run")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<MrpRunAccepted> run(@Valid @RequestBody MrpRunRequest request) {
        return ApiResponse.ok(jobLauncher.launch(
                request.productionPlanId(), request.targetFrom(), request.targetTo()));
    }

    /**
     * @param targetFrom 소요 대상 구간 시작. <b>발주일 구간이 아니라 소요일 구간</b>이다
     */
    public record MrpRunRequest(
            @NotNull @Positive Long productionPlanId,
            @NotNull LocalDate targetFrom,
            @NotNull LocalDate targetTo) {
    }
}
