package com.madp.common.api;

import com.madp.common.api.dto.SnapshotDigest;

import java.util.List;

/**
 * production 스냅샷 — 확정 생산계획의 재발행과 대조. {@link MasterSnapshotPort}와 같은 역할이다.
 *
 * <p>발행하는 쪽마다 포트를 따로 둔다. 서비스가 나뉘면 각자 다른 서비스를 부르게 된다.
 */
public interface ProductionSnapshotPort {

    /** 확정된 생산계획 전체의 스냅샷을 재발행한다. @return 재발행한 계획 수 */
    int replayConfirmedPlans();

    /** 확정 생산계획의 건수와 체크섬. */
    List<SnapshotDigest> digest();
}
