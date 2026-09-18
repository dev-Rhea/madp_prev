package com.madp.domain.scm.api;

import com.madp.common.api.MasterSnapshotPort;
import com.madp.common.api.ProductionSnapshotPort;
import com.madp.common.api.dto.SnapshotDigest;
import com.madp.common.web.response.ApiResponse;
import com.madp.domain.scm.infrastructure.readmodel.ReadModelStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * scm Read-Model 운영 API — 운영 런북 4.3.
 *
 * <pre>
 *   POST /api/v1/scm/read-model/resync      원천 모듈에 스냅샷 재발행 요청   ADMIN
 *   GET  /api/v1/scm/read-model/reconcile   원천과 건수·체크섬 대조          ADMIN
 *   GET  /api/v1/scm/read-model/status      적재 건수와 현재 읽기 출처        ADMIN
 * </pre>
 *
 * <p><b>Read-Model을 고치는 API는 없다.</b> 재동기화도 원천이 스냅샷 이벤트를 다시 내고
 * 평소와 같은 소비 경로로 들어온다. 이미 같은 버전을 가진 품목·계획은 건너뛴다.
 */
@RestController
@RequestMapping("/api/v1/scm/read-model")
public class ReadModelController {

    private final MasterSnapshotPort masterSnapshots;
    private final ProductionSnapshotPort productionSnapshots;
    private final ReadModelStore store;
    private final boolean readModelEnabled;

    public ReadModelController(MasterSnapshotPort masterSnapshots,
                               ProductionSnapshotPort productionSnapshots,
                               ReadModelStore store,
                               @Value("${madp.scm.read-model.enabled:false}") boolean enabled) {
        this.masterSnapshots = masterSnapshots;
        this.productionSnapshots = productionSnapshots;
        this.store = store;
        this.readModelEnabled = enabled;
    }

    /**
     * 동기 처리다. 품목 10만 건이면 분 단위가 걸린다 — 초기 적재나 drift 복구처럼 드물게
     * 부르는 운영 작업이라 배치로 빼지 않았다.
     *
     * @param rebuild true면 Read-Model을 비우고 채운다. 대조가 원천에 없는 행(고아)을 잡았을 때만
     *                쓴다 — 재발행만으로는 그 행이 지워지지 않는다
     */
    // @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/resync")
    public ApiResponse<Map<String, Object>> resync(
            @RequestParam(defaultValue = "false") boolean rebuild) {
        if (rebuild) {
            store.clear();
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("rebuilt", rebuild);
        body.put("master", masterSnapshots.replayAll());
        body.put("productionPlans", productionSnapshots.replayConfirmedPlans());
        body.put("readModel", store.counts());
        return ApiResponse.ok(body);
    }

    /**
     * 종류마다 원천과 Read-Model의 건수·체크섬을 나란히 놓는다. {@code inSync}가 전부
     * true여야 스위치를 켜도 된다. 어긋났으면 {@code /resync}로 메운다.
     *
     * <p>체크섬은 버전까지 포함한다 — 건수가 같아도 수정 하나가 빠졌으면 다르게 나온다.
     */
    // @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/reconcile")
    public ApiResponse<Map<String, Object>> reconcile() {
        List<SnapshotDigest> source = new ArrayList<>(masterSnapshots.digest());
        source.addAll(productionSnapshots.digest());
        Map<String, SnapshotDigest> projected = store.digest().stream()
                .collect(Collectors.toMap(SnapshotDigest::kind, Function.identity()));

        List<Map<String, Object>> kinds = new ArrayList<>();
        boolean allInSync = true;
        for (SnapshotDigest expected : source) {
            // 원천이 내는 요약 중 scm이 담지 않는 종류(라인 등)는 대조하지 않는다.
            // scm 쪽 요약은 자기가 담는 네 종류를 항상 내므로, 빠진 종류는 여기서만 생긴다
            if (!projected.containsKey(expected.kind())) {
                continue;
            }
            SnapshotDigest actual = projected.get(expected.kind());
            boolean inSync = actual != null
                    && actual.count() == expected.count()
                    && expected.checksum().equals(actual.checksum());
            allInSync &= inSync;

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("kind", expected.kind());
            row.put("sourceCount", expected.count());
            row.put("readModelCount", actual == null ? null : actual.count());
            row.put("inSync", inSync);
            kinds.add(row);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("inSync", allInSync);
        body.put("kinds", kinds);
        return ApiResponse.ok(body);
    }

    // @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("source", readModelEnabled ? "READ_MODEL" : "SOURCE_MODULES");
        body.put("readModel", store.counts());
        return ApiResponse.ok(body);
    }
}
