package com.madp.domain.scm.batch;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * MRP 배치 설정.
 *
 * @param skipLimit    <b>skip 허용 상한.</b> 기준정보가 없어 계산하지 못한 품목이 이보다
 *                     많으면 회차 자체를 실패로 끝낸다. 구멍이 100개를 넘는 계획은
 *                     "일부 결손"이 아니라 그냥 못 쓰는 계획이고, 그걸 COMPLETED로
 *                     내보내면 계획자가 믿고 발주한다
 * @param maxAttempts  일시적 실패(락 경합·커넥션 끊김) 재시도 횟수. 계산 오류는 재시도해도
 *                     같은 결과가 나오므로 대상이 아니다
 * @param lockTtl      분산 락 TTL. 배치 예상 시간보다 넉넉해야 한다 — 짧으면 실행 도중
 *                     락이 풀려 두 번째 실행이 들어온다
 * @param resultChunk  결과 저장 배치 크기
 */
@ConfigurationProperties(prefix = "madp.scm.mrp.batch")
public record MrpBatchProperties(
        int skipLimit,
        int maxAttempts,
        Duration lockTtl,
        int resultChunk) {

    public MrpBatchProperties {
        if (skipLimit < 0) {
            throw new IllegalArgumentException("skipLimit must not be negative: " + skipLimit);
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be at least 1: " + maxAttempts);
        }
        if (resultChunk < 1) {
            throw new IllegalArgumentException("resultChunk must be at least 1: " + resultChunk);
        }
    }

    /** 운영 런북 기준값 — skip 100건, 재시도 3회, 락 30분. */
    public static MrpBatchProperties defaults() {
        return new MrpBatchProperties(100, 3, Duration.ofMinutes(30), 1000);
    }

    public boolean exceedsSkipLimit(int skipped) {
        return skipped > skipLimit;
    }
}
