package com.madp.domain.master.api;

import com.madp.common.api.ItemQueryPort;
import com.madp.common.api.LineQueryPort;
import com.madp.common.api.MasterSnapshotPort;
import com.madp.common.api.dto.ItemInfo;
import com.madp.common.api.dto.LineInfo;
import com.madp.common.api.dto.SnapshotDigest;
import com.madp.domain.master.application.CalendarSnapshotLoader;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 서비스 간 조회 API (MSA ④). 다른 서비스의 포트 구현(HTTP 클라이언트)이 부른다.
 *
 * <pre>
 *   GET  /internal/master/items/{id}          ItemInfo (없으면 404)
 *   POST /internal/master/items/lookup        [id…] → [ItemInfo…]
 *   GET  /internal/master/lines/{id}          LineInfo (없으면 404)
 *   GET  /internal/master/lines?plantId=      활성 라인
 *   GET  /internal/master/calendar            등록일 → 가동 여부
 *   POST /internal/master/snapshots/replay    스냅샷 재발행
 *   GET  /internal/master/snapshots/digest    대조용 요약
 * </pre>
 *
 * <p><b>공개 API와 경로를 가른다.</b> {@code /api/v1/**}은 사람과 화면이 쓰는 계약이라 응답을
 * {@code ApiResponse}로 감싸고 표현을 자유롭게 바꾼다. 이쪽은 포트 계약({@code common-api}의
 * DTO)을 그대로 싣는다 — 포트가 바뀌지 않는 한 바뀌지 않는다. 게이트웨이가 붙으면
 * {@code /internal/**}은 외부로 열지 않는다.
 *
 * <p>로직이 없다. master 안의 포트 구현을 그대로 부른다 — 모놀리식에서 같은 프로세스로
 * 부르던 것과 같은 답이어야 한다.
 */
@RestController
@RequestMapping("/internal/master")
public class MasterInternalController {

    private final ItemQueryPort items;
    private final LineQueryPort lines;
    private final CalendarSnapshotLoader calendars;
    private final MasterSnapshotPort snapshots;

    public MasterInternalController(ItemQueryPort items, LineQueryPort lines,
                                    CalendarSnapshotLoader calendars,
                                    MasterSnapshotPort snapshots) {
        this.items = items;
        this.lines = lines;
        this.calendars = calendars;
        this.snapshots = snapshots;
    }

    @GetMapping("/items/{itemId}")
    public ResponseEntity<ItemInfo> item(@PathVariable long itemId) {
        return ResponseEntity.of(items.findById(itemId));
    }

    @PostMapping("/items/lookup")
    public List<ItemInfo> items(@RequestBody List<Long> itemIds) {
        return items.findAllByIds(itemIds);
    }

    @GetMapping("/lines/{lineId}")
    public ResponseEntity<LineInfo> line(@PathVariable long lineId) {
        return ResponseEntity.of(lines.findById(lineId));
    }

    @GetMapping("/lines")
    public List<LineInfo> activeLines(@RequestParam long plantId) {
        return lines.findActiveByPlant(plantId);
    }

    /**
     * 계산기가 아니라 등록 내역을 보낸다. 계산기({@code BitSetWorkingCalendar})는 직렬화할
     * 속성이 없다 — Redis 캐시에서 이미 겪은 일이다 ({@code CalendarSnapshotLoader} 참고).
     * 받는 쪽이 같은 팩토리로 조립한다.
     */
    @GetMapping("/calendar")
    public Map<LocalDate, Boolean> calendar(
            @RequestParam long plantId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return calendars.load(plantId, from, to).registrations();
    }

    @PostMapping("/snapshots/replay")
    public MasterSnapshotPort.ReplayResult replay() {
        return snapshots.replayAll();
    }

    @GetMapping("/snapshots/digest")
    public List<SnapshotDigest> digest() {
        return snapshots.digest();
    }
}
