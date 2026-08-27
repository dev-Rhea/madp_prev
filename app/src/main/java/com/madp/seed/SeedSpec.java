package com.madp.seed;

/**
 * 더미 데이터 생성 사양.
 *
 * <p><b>{@code scale}이 핵심이다.</b> 개발 중에는 1/10로 빠르게 돌리고, 성능 측정 때만
 * 전체를 생성한다. 매번 10만 품목을 만들면 개발 루프가 늘어진다.
 *
 * <p><b>{@code randomSeed}를 고정한다.</b> 같은 입력이면 같은 데이터가 나와야
 * 성능 Before/After 비교가 성립한다. 측정할 때마다 데이터가 달라지면 개선인지
 * 운인지 알 수 없다.
 *
 * @param scale       1.0이면 전체, 0.1이면 1/10
 * @param randomSeed  난수 시드
 * @param levelCounts 레벨별 품목 수. 인덱스가 곧 레벨이며 <b>합이 전체 품목 수</b>다
 * @param plantId     생성 대상 공장
 * @param warehouseId 재고를 넣을 창고
 */
public record SeedSpec(
        double scale,
        long randomSeed,
        int[] levelCounts,
        int minChildren,
        int maxChildren,
        long plantId,
        long warehouseId) {

    /** 계획 문서 기준 — 품목 10만. */
    public static final int[] FULL_LEVEL_COUNTS = {2_000, 8_000, 20_000, 30_000, 40_000};

    /** 로컬 개발 환경 가이드 의사코드 값 — {@code randomBetween(3, 8)}. */
    public static final int DOC_MIN_CHILDREN = 3;

    /**
     * @see #DOC_MIN_CHILDREN
     *
     * <p><b>이 값으로는 BOM이 약 33만 건이다.</b> 하위를 가질 수 있는 것은 최하위를 뺀
     * 6만 품목이고 평균 5.5개면 33만이다 — 같은 문서가 목표로 적은 "BOM 50만"과 맞지 않는다.
     * 50만을 채우려면 상한이 14 근처여야 한다.
     */
    public static final int DOC_MAX_CHILDREN = 8;

    /** BOM 50만 건을 목표로 할 때의 상한. */
    public static final int MAX_CHILDREN_FOR_500K = 14;

    public SeedSpec {
        if (scale <= 0 || scale > 1.0) {
            throw new IllegalArgumentException("scale must be in (0, 1]: " + scale);
        }
        if (levelCounts == null || levelCounts.length < 2) {
            throw new IllegalArgumentException("levelCounts needs at least two levels");
        }
        if (minChildren < 1 || maxChildren < minChildren) {
            throw new IllegalArgumentException(
                    "invalid children range: " + minChildren + ".." + maxChildren);
        }
        levelCounts = levelCounts.clone();
    }

    /** 하위 품목 수는 문서 기본값(3~8)을 쓴다. */
    public SeedSpec(double scale, long randomSeed, int[] levelCounts,
                    long plantId, long warehouseId) {
        this(scale, randomSeed, levelCounts,
                DOC_MIN_CHILDREN, DOC_MAX_CHILDREN, plantId, warehouseId);
    }

    public static SeedSpec full() {
        return new SeedSpec(1.0, 42L, FULL_LEVEL_COUNTS, 1L, 1L);
    }

    /** 개발용 1/10. 품목 1만. */
    public static SeedSpec small() {
        return new SeedSpec(0.1, 42L, FULL_LEVEL_COUNTS, 1L, 1L);
    }

    /**
     * 품목 100건. <b>파이프라인이 끝까지 도는지 확인하는 용도다.</b>
     *
     * <p>레벨 구성이 { 2 / 8 / 20 / 30 / 40}이라 5단계 BOM이 그대로 유지된다.
     * 규모만 줄이고 구조는 남기므로 LLC 순서·다단계 전개·Pegging이 전부 동작한다.
     *
     * <p><b>성능 수치를 내는 데는 쓸 수 없다.</b> 100행에서는 JDBC 배치 insert의 효과가
     * JVM 워밍업과 커넥션 셋업에 묻힌다. 다만 N+1 제거는 <b>행 수가 아니라 쿼리 수</b>의
     * 문제라 이 규모에서도 그대로 드러난다 — 조립 단계가 200쿼리에서 5쿼리가 된다.
     */
    public static SeedSpec tiny() {
        return new SeedSpec(0.001, 42L, FULL_LEVEL_COUNTS, 1L, 1L);
    }

    /** BOM 규모를 키운다. 성능 측정에서 목표 건수를 맞출 때 쓴다. */
    public SeedSpec withChildren(int min, int max) {
        return new SeedSpec(scale, randomSeed, levelCounts, min, max, plantId, warehouseId);
    }

    public int levelCount() {
        return levelCounts.length;
    }

    /** scale을 적용한 레벨별 품목 수. 최소 1개는 보장한다. */
    public int itemsAt(int level) {
        return Math.max(1, (int) Math.round(levelCounts[level] * scale));
    }

    public int totalItems() {
        int total = 0;
        for (int level = 0; level < levelCounts.length; level++) {
            total += itemsAt(level);
        }
        return total;
    }

    /** 최하위 레벨. 원자재(ROH)가 되는 레벨이다. */
    public int deepestLevel() {
        return levelCounts.length - 1;
    }
}
