package com.madp.domain.master.domain.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * BOM 등록 시 순환 참조를 막는다. MRP 정확도의 뿌리 두 가지 중 하나다.
 *
 * <p><b>판정 원리</b> — {@code parent -> child} 간선을 추가했을 때 순환이 생기는 조건은
 * "기존 그래프에서 {@code child}로부터 {@code parent}에 도달할 수 있다"는 것뿐이다.
 * 따라서 전체 그래프를 훑지 않고 {@code child} 아래만 DFS로 내려가면 된다.
 *
 * <p><b>재귀 대신 명시적 스택</b> — 품목 10만 / BOM 50만 규모에서 재귀 DFS는
 * {@code StackOverflowError}로 죽는다. 깊이가 얕은 정상 데이터에서는 문제가 없지만,
 * 순환 검증기는 <em>비정상 데이터를 만나는 것이 존재 이유</em>이므로 최악을 가정한다.
 *
 * <p><b>탐색 상태</b> — 고전적인 white/gray/black DFS다.
 * <ul>
 *   <li>{@code onPath} (gray) — 현재 경로. 여기서 다시 만나면 순환</li>
 *   <li>{@code finished} (black) — 탐색을 마쳤고 순환이 없던 서브트리. 재방문하지 않는다</li>
 * </ul>
 * {@code finished} 덕분에 다이아몬드 구조(동일 자재가 여러 경로로 등장)에서 지수적으로
 * 폭발하지 않고 O(V+E)로 끝난다.
 *
 * <p>이 클래스는 DB·Spring에 의존하지 않는다. BOM 조회는 {@link BomEdgeProvider}로 주입받는다.
 */
public final class BomCycleValidator {

    /** {@code madp.master.bom.max-depth} 기본값. */
    public static final int DEFAULT_MAX_DEPTH = 20;

    private final int maxDepth;

    public BomCycleValidator() {
        this(DEFAULT_MAX_DEPTH);
    }

    /**
     * @param maxDepth 신규 하위 품목 아래로 허용할 최대 전개 깊이. 초과 시 ERR_SC_027
     */
    public BomCycleValidator(int maxDepth) {
        if (maxDepth < 1) {
            throw new IllegalArgumentException("maxDepth must be at least 1: " + maxDepth);
        }
        this.maxDepth = maxDepth;
    }

    /**
     * BOM 등록 플로우에서 호출한다. 문제가 없으면 조용히 반환한다.
     *
     * @throws BomCycleException         자기 참조(ERR_SC_021) 또는 순환 참조(ERR_SC_020)
     * @throws BomDepthExceededException 최대 깊이 초과(ERR_SC_027)
     */
    public void validate(long parentItemId, long childItemId, BomEdgeProvider edges) {
        findCycle(parentItemId, childItemId, edges).ifPresent(cyclePath -> {
            throw parentItemId == childItemId
                    ? BomCycleException.selfReference(parentItemId)
                    : BomCycleException.cycle(cyclePath);
        });
    }

    /**
     * 예외를 던지지 않는 판정. 순환이 있으면 그 경로를, 없으면 {@link Optional#empty()}를 반환한다.
     *
     * <p>대량 검증(더미 데이터 생성기, 배치 사전 점검)처럼 예외 비용이 부담스러운 곳에서 쓴다.
     *
     * @return 순환 경로. 첫 원소와 마지막 원소가 같다
     * @throws BomDepthExceededException 최대 깊이 초과. 이쪽은 순환과 성격이 달라 그대로 던진다
     */
    public Optional<List<Long>> findCycle(long parentItemId, long childItemId, BomEdgeProvider edges) {
        Objects.requireNonNull(edges, "edges must not be null");

        if (parentItemId == childItemId) {
            return Optional.of(List.of(parentItemId, childItemId));
        }

        Set<Long> finished = new HashSet<>();
        // 순서를 보존해야 순환 경로를 복원할 수 있다. 일반 HashSet이면 경로가 뒤섞인다.
        Set<Long> onPath = new LinkedHashSet<>();
        Deque<Frame> stack = new ArrayDeque<>();

        stack.push(frameFor(childItemId, edges));
        onPath.add(childItemId);

        while (!stack.isEmpty()) {
            Frame frame = stack.peek();

            if (!frame.children.hasNext()) {
                stack.pop();
                onPath.remove(frame.itemId);
                finished.add(frame.itemId);
                continue;
            }

            long next = frame.children.next();

            if (next == parentItemId) {
                // child로부터 parent에 도달했다 == 추가하려는 간선이 순환을 만든다
                return Optional.of(closeCycle(parentItemId, onPath));
            }
            if (onPath.contains(next)) {
                // 저장된 데이터에 이미 순환이 있다. 등록과 무관하게 보고해야 한다
                return Optional.of(closeCycle(next, onPath));
            }
            if (finished.contains(next)) {
                continue;
            }
            if (onPath.size() >= maxDepth) {
                throw new BomDepthExceededException(maxDepth, next);
            }

            stack.push(frameFor(next, edges));
            onPath.add(next);
        }

        return Optional.empty();
    }

    private static Frame frameFor(long itemId, BomEdgeProvider edges) {
        List<Long> children = edges.childrenOf(itemId);
        return new Frame(itemId, (children == null ? List.<Long>of() : children).iterator());
    }

    /**
     * 현재 경로를 {@code closing}에서 닫아 순환 경로를 만든다.
     *
     * <p>{@code closing}이 경로 안에 있으면(기존 데이터의 순환) 그 지점부터 잘라내고,
     * 경로 밖이면(아직 등록되지 않은 parent) 앞뒤로 붙인다. 어느 쪽이든 결과의
     * 첫 원소와 마지막 원소가 같다.
     */
    private static List<Long> closeCycle(long closing, Set<Long> onPath) {
        List<Long> path = new ArrayList<>(onPath);
        int start = path.indexOf(closing);

        List<Long> cycle = new ArrayList<>();
        if (start >= 0) {
            cycle.addAll(path.subList(start, path.size()));
        } else {
            cycle.add(closing);
            cycle.addAll(path);
        }
        cycle.add(closing);
        return List.copyOf(cycle);
    }

    public int maxDepth() {
        return maxDepth;
    }

    /** DFS 스택 한 칸. 자식 이터레이터를 들고 있어야 재개 지점을 기억할 수 있다. */
    private record Frame(long itemId, Iterator<Long> children) {
    }
}
