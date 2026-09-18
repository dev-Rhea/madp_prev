package com.madp.domain.production.api;

import com.madp.common.api.MasterSnapshotPort;
import com.madp.common.api.dto.SnapshotDigest;
import com.madp.common.web.response.ApiResponse;
import com.madp.domain.production.infrastructure.readmodel.ProductionReadModelStore;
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
 * production Read-Model 운영 API. scm의 {@code ReadModelController}와 같은 모양이다.
 *
 * <pre>
 *   POST /api/v1/production/read-model/resync      master에 스냅샷 재발행 요청   ADMIN
 *   GET  /api/v1/production/read-model/reconcile   master와 건수·체크섬 대조     ADMIN
 *   GET  /api/v1/production/read-model/status      적재 건수와 현재 읽기 출처      ADMIN
 * </pre>
 *
 * <p>재발행은 master 전체 스냅샷이다. scm과 production이 같은 이벤트를 받으므로 한쪽에서
 * 요청해도 양쪽이 채워진다 — 각자 {@code processed_event}로 따로 판정한다.
 */
@RestController
@RequestMapping("/api/v1/production/read-model")
public class ProductionReadModelController {

    private final MasterSnapshotPort masterSnapshots;
    private final ProductionReadModelStore store;
    private final boolean readModelEnabled;

    public ProductionReadModelController(
            MasterSnapshotPort masterSnapshots,
            ProductionReadModelStore store,
            @Value("${madp.production.read-model.enabled:false}") boolean enabled) {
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

    /** production이 담는 종류(품목·캘린더·라인)만 대조한다. BOM은 production이 읽지 않는다. */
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
