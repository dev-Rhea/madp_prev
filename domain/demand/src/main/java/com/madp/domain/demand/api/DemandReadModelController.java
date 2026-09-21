package com.madp.domain.demand.api;

import com.madp.common.api.MasterSnapshotPort;
import com.madp.common.api.dto.SnapshotDigest;
import com.madp.common.web.response.ApiResponse;
import com.madp.domain.demand.infrastructure.readmodel.DemandReadModelStore;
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
 * demand Read-Model 운영 API. scm · production의 것과 같은 모양이다.
 *
 * <pre>
 *   POST /api/v1/demand/read-model/resync      master에 스냅샷 재발행 요청   ADMIN
 *   GET  /api/v1/demand/read-model/reconcile   master와 건수·체크섬 대조     ADMIN
 *   GET  /api/v1/demand/read-model/status      적재 건수와 현재 읽기 출처      ADMIN
 * </pre>
 */
@RestController
@RequestMapping("/api/v1/demand/read-model")
public class DemandReadModelController {

    private final MasterSnapshotPort masterSnapshots;
    private final DemandReadModelStore store;
    private final boolean readModelEnabled;

    public DemandReadModelController(
            MasterSnapshotPort masterSnapshots,
            DemandReadModelStore store,
            @Value("${madp.demand.read-model.enabled:false}") boolean enabled) {
        this.masterSnapshots = masterSnapshots;
        this.store = store;
        this.readModelEnabled = enabled;
    }

    /**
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
        body.put("readModel", store.counts());
        return ApiResponse.ok(body);
    }

    /** demand가 담는 종류(품목)만 대조한다. */
    // @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/reconcile")
    public ApiResponse<Map<String, Object>> reconcile() {
        Map<String, SnapshotDigest> projected = store.digest().stream()
                .collect(Collectors.toMap(SnapshotDigest::kind, Function.identity()));

        List<Map<String, Object>> kinds = new ArrayList<>();
        boolean allInSync = true;
        for (SnapshotDigest expected : masterSnapshots.digest()) {
            SnapshotDigest actual = projected.get(expected.kind());
            if (actual == null) {
                continue;
            }
            boolean inSync = actual.count() == expected.count()
                    && expected.checksum().equals(actual.checksum());
            allInSync &= inSync;

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("kind", expected.kind());
            row.put("sourceCount", expected.count());
            row.put("readModelCount", actual.count());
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
        body.put("source", readModelEnabled ? "READ_MODEL" : "MASTER");
        body.put("readModel", store.counts());
        return ApiResponse.ok(body);
    }
}
