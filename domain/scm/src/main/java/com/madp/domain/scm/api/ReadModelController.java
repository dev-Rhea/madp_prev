package com.madp.domain.scm.api;

import com.madp.common.api.MasterSnapshotReplayPort;
import com.madp.common.web.response.ApiResponse;
import com.madp.domain.scm.infrastructure.readmodel.MasterReadModelStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * scm Read-Model 운영 API — 운영 런북 4.3.
 *
 * <pre>
 *   POST /api/v1/scm/read-model/resync   master에 스냅샷 재발행 요청   ADMIN
 *   GET  /api/v1/scm/read-model/status   적재 건수와 현재 읽기 출처     ADMIN
 * </pre>
 *
 * <p><b>Read-Model을 고치는 API는 없다.</b> 재동기화도 master가 스냅샷 이벤트를 다시 내고
 * 평소와 같은 소비 경로로 들어온다. 이미 같은 버전을 가진 품목은 건너뛴다.
 */
@RestController
@RequestMapping("/api/v1/scm/read-model")
public class ReadModelController {

    private final MasterSnapshotReplayPort replayPort;
    private final MasterReadModelStore store;
    private final boolean readModelEnabled;

    public ReadModelController(MasterSnapshotReplayPort replayPort,
                               MasterReadModelStore store,
                               @Value("${madp.scm.read-model.enabled:false}") boolean enabled) {
        this.replayPort = replayPort;
        this.store = store;
        this.readModelEnabled = enabled;
    }

    /**
     * 동기 처리다. 품목 10만 건이면 분 단위가 걸린다 — 초기 적재나 drift 복구처럼 드물게
     * 부르는 운영 작업이라 배치로 빼지 않았다.
     */
    // @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/resync")
    public ApiResponse<Map<String, Object>> resync() {
        MasterSnapshotReplayPort.ReplayResult replayed = replayPort.replayAll();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("replayed", replayed);
        body.put("readModel", store.counts());
        return ApiResponse.ok(body);
    }

    // @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("source", readModelEnabled ? "READ_MODEL" : "MASTER");
        body.put("readModel", store.counts());
        return ApiResponse.ok(body);
    }
}
