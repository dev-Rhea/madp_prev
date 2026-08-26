package com.madp.domain.scm.domain.repository;

import java.time.Duration;

/**
 * MRP 중복 실행 방지 락.
 *
 * <p>인터페이스로 둔 이유는 <b>Redis 없이 테스트하기 위해서</b>다. 락은 실패 경로가
 * 핵심인데(이미 잠겨 있음, 남의 락 해제 시도), 그걸 확인하려고 Redis를 띄울 수는 없다.
 *
 * <p>9월 MSA 전환 시 구현이 Redisson 등으로 바뀌어도 호출 측은 그대로다.
 */
public interface MrpLock {

    /**
     * 락을 잡는다.
     *
     * @param ttl 자동 해제까지의 시간. 프로세스가 강제 종료돼도 계획이 영구히
     *            잠기지 않게 하는 안전장치다
     * @return 해제에 쓸 토큰. <b>이미 잠겨 있으면 null</b>
     */
    String acquire(long productionPlanId, Duration ttl);

    /**
     * 락을 푼다. <b>내가 잡은 락일 때만 풀린다.</b>
     *
     * @return 실제로 풀렸으면 true. false면 TTL이 먼저 만료돼 다른 실행이 잡은 뒤다
     */
    boolean release(long productionPlanId, String token);

    boolean isLocked(long productionPlanId);
}
