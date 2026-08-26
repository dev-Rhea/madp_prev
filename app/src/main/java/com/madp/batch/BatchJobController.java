package com.madp.batch;

import com.madp.batch.BatchJobService.BatchJobDetail;
import com.madp.batch.BatchJobService.BatchJobSummary;
import com.madp.common.web.response.ApiResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 배치 공통 API — API 명세서 5장.
 *
 * <pre>
 *   GET  /api/v1/batch/jobs/{id}          실행 상태 조회   ADMIN
 *   GET  /api/v1/batch/jobs               실행 이력       ADMIN  ?jobName=&status=&from=&to=
 *   POST /api/v1/batch/jobs/{id}/stop     중단            ADMIN
 *   POST /api/v1/batch/jobs/{id}/restart  재시작          ADMIN
 * </pre>
 *
 * <p><b>도메인별로 두지 않고 여기 모은다.</b> 배치 실행 정보는 Spring Batch 메타 테이블
 * 하나에 있고, 도메인마다 상태 API를 만들면 같은 테이블을 여러 번 감싸게 된다.
 *
 * <p>인증은 9월이다. 권한 표기는 명세서 기준이며 {@code @PreAuthorize}는 그때 붙는다.
 */
@RestController
@RequestMapping("/api/v1/batch/jobs")
public class BatchJobController {

    private final BatchJobService batchJobService;

    public BatchJobController(BatchJobService batchJobService) {
        this.batchJobService = batchJobService;
    }

    @GetMapping("/{jobExecutionId}")
    public ApiResponse<BatchJobDetail> find(@PathVariable long jobExecutionId) {
        return ApiResponse.ok(batchJobService.find(jobExecutionId));
    }

    @GetMapping
    public ApiResponse<List<BatchJobSummary>> search(
            @RequestParam(required = false) String jobName,
            @RequestParam(required = false) String status,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

        return ApiResponse.ok(batchJobService.search(jobName, status, from, to));
    }

    /**
     * 중단 요청. <b>즉시 멈추지 않고 STOPPING 상태가 된다.</b>
     *
     * <p>실행 중인 Step이 다음 커밋 지점에서 스스로 빠져나온다. 계산 한복판에서
     * 스레드를 죽이면 절반만 저장된 회차가 남는다.
     */
    @PostMapping("/{jobExecutionId}/stop")
    public ApiResponse<BatchJobDetail> stop(@PathVariable long jobExecutionId) {
        return ApiResponse.ok(batchJobService.stop(jobExecutionId));
    }

    @PostMapping("/{jobExecutionId}/restart")
    public ApiResponse<BatchJobDetail> restart(@PathVariable long jobExecutionId) {
        return ApiResponse.ok(batchJobService.restart(jobExecutionId));
    }
}
