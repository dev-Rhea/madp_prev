package com.madp.domain.scm.infrastructure.lock;

import com.madp.domain.scm.domain.repository.MrpLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * MRP 중복 실행 방지 락. 키는 ERD PART 4의 {@code scm:lock:mrp:{planId}}.
 *
 * <h2>왜 필요한가</h2>
 * 같은 생산계획으로 MRP가 두 번 동시에 돌면 결과 행이 뒤섞인다. 한쪽이 지우는 도중에
 * 다른 쪽이 쓰면 회차 하나가 절반씩 두 계산의 산물이 되고, 그건 <b>어느 쪽으로도 맞지
 * 않는 계획</b>이다. 예외도 나지 않는다.
 *
 * <h2>토큰 없이 풀면 남의 락을 푼다</h2>
 * 이 패턴에서 가장 흔한 결함이다. TTL이 만료된 뒤 다른 실행이 같은 키로 락을 잡았는데,
 * 늦게 끝난 첫 실행이 {@code DEL}을 날리면 <b>남의 락이 풀린다.</b> 그 순간 세 번째
 * 실행까지 들어와 셋이 동시에 쓰게 된다.
 *
 * <p>그래서 잠글 때 고유 토큰을 값으로 넣고, 풀 때 <b>내 토큰일 때만</b> 지운다.
 * 확인과 삭제 사이에 틈이 있으면 안 되므로 Lua로 원자적으로 처리한다.
 *
 * <p><b>TTL은 배치가 죽었을 때의 안전장치다.</b> 프로세스가 강제 종료되면 해제 코드가
 * 돌지 않으므로, TTL이 없으면 그 계획은 영원히 잠긴 채로 남는다.
 */
@Component
public class RedisMrpLock implements MrpLock {

    private static final Logger log = LoggerFactory.getLogger(RedisMrpLock.class);

    private static final String KEY_PREFIX = "scm:lock:mrp:";

    /** 내 토큰일 때만 지운다. 확인과 삭제가 한 번에 일어나야 한다. */
    private static final RedisScript<Long> RELEASE_IF_MINE = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            else
                return 0
            end
            """, Long.class);

    private final StringRedisTemplate redis;

    public RedisMrpLock(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public String acquire(long productionPlanId, Duration ttl) {
        String token = UUID.randomUUID().toString();
        Boolean acquired = redis.opsForValue()
                .setIfAbsent(key(productionPlanId), token, ttl);

        if (Boolean.TRUE.equals(acquired)) {
            log.debug("acquired mrp lock for production plan {} (ttl={})",
                    productionPlanId, ttl);
            return token;
        }
        return null;
    }

    @Override
    public boolean release(long productionPlanId, String token) {
        if (token == null) {
            return false;
        }
        Long removed = redis.execute(RELEASE_IF_MINE, List.of(key(productionPlanId)), token);
        boolean released = removed != null && removed > 0;

        if (!released) {
            // TTL이 먼저 만료됐고 그 사이 다른 실행이 락을 잡았을 수 있다.
            // 배치가 TTL보다 오래 걸렸다는 신호이므로 조용히 넘기지 않는다
            log.warn("mrp lock for production plan {} was not held by this run — "
                    + "the run outlived its TTL", productionPlanId);
        }
        return released;
    }

    @Override
    public boolean isLocked(long productionPlanId) {
        return Boolean.TRUE.equals(redis.hasKey(key(productionPlanId)));
    }

    private static String key(long productionPlanId) {
        return KEY_PREFIX + productionPlanId;
    }
}
