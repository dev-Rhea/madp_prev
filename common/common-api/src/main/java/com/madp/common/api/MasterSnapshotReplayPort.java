package com.madp.common.api;

/**
 * 기준정보 스냅샷 재발행 요청. 구독 측 Read-Model을 다시 채울 때 쓴다.
 *
 * <p><b>소비자가 master 테이블을 직접 복사하지 않는다.</b> 재동기화도 평소와 같은 스냅샷
 * 이벤트로 흐르게 해야 Read-Model이 이벤트로만 바뀐다는 규칙이 지켜진다. 그 경로는
 * 중복·순서 역전 방어를 그대로 거친다 — 이미 같은 버전을 가진 품목은 건너뛴다.
 *
 * <p>모놀리식에서는 master가 직접 구현한다. 서비스가 나뉘면 master의 재발행 API를
 * 부르는 클라이언트로 바뀐다.
 */
public interface MasterSnapshotReplayPort {

    /** 품목 전체, 이어서 BOM 상위 품목 전체의 스냅샷을 재발행한다. */
    ReplayResult replayAll();

    /**
     * @param items      재발행한 품목 스냅샷 수 (삭제된 품목 포함)
     * @param bomParents 재발행한 BOM 상위 품목 수
     */
    record ReplayResult(int items, int bomParents, long elapsedMillis) {
    }
}
