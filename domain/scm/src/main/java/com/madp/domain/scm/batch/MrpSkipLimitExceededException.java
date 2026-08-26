package com.madp.domain.scm.batch;

/**
 * skip된 품목이 상한을 넘었다. 배치를 실패로 끝낸다.
 *
 * <p>기준정보 구멍이 상한을 넘는 계획은 "일부 결손"이 아니라 못 쓰는 계획이다.
 * 결과 행은 남겨 둔다 — 무엇이 왜 빠졌는지가 조치의 출발점이다.
 *
 * <p>{@link RuntimeException}이지 {@code BusinessException}이 아니다. HTTP 응답으로
 * 나가는 오류가 아니라 배치 종료 사유이며, 상태 조회 API가 실패 메시지로 읽는다.
 */
public class MrpSkipLimitExceededException extends RuntimeException {

    private final int skipped;
    private final int limit;

    public MrpSkipLimitExceededException(int skipped, int limit) {
        super("MRP skipped " + skipped + " items, exceeding the limit of " + limit
                + " — master data is too incomplete to trust this run");
        this.skipped = skipped;
        this.limit = limit;
    }

    public int skipped() {
        return skipped;
    }

    public int limit() {
        return limit;
    }
}
