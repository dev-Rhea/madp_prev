package com.madp.common.api;

import com.madp.common.api.dto.SnapshotDigest;

import java.util.List;

/**
 * master 스냅샷 — 재발행과 대조. 구독 측 Read-Model을 다시 채우거나 어긋났는지 볼 때 쓴다.
 *
 * <p><b>소비자가 master 테이블을 직접 복사하지 않는다.</b> 재동기화도 평소와 같은 스냅샷
 * 이벤트로 흐르게 해야 Read-Model이 이벤트로만 바뀐다는 규칙이 지켜진다. 그 경로는
 * 중복·순서 역전 방어를 그대로 거친다 — 이미 같은 버전을 가진 품목은 건너뛴다.
 *
 * <p>모놀리식에서는 master가 직접 구현한다. 서비스가 나뉘면 master의 API를 부르는
 * 클라이언트로 바뀐다.
 */
public interface MasterSnapshotPort {

    /** 품목, BOM 상위 품목, 캘린더(공장·월), 라인 전체의 스냅샷을 재발행한다. */
    ReplayResult replayAll();

    /** 품목 · BOM · 캘린더 · 라인의 건수와 체크섬. Read-Model 쪽과 같은 식으로 계산한다. */
    List<SnapshotDigest> digest();

    /**
     * @param items          재발행한 품목 스냅샷 수 (삭제된 품목 포함)
     * @param bomParents     재발행한 BOM 상위 품목 수
     * @param calendarMonths 재발행한 (공장, 월) 수
     * @param lines          재발행한 라인 수
     */
    record ReplayResult(int items, int bomParents, int calendarMonths, int lines,
                        long elapsedMillis) {
    }
}
