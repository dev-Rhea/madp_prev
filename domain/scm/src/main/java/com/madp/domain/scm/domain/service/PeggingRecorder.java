package com.madp.domain.scm.domain.service;

import com.madp.domain.scm.domain.vo.PeggingLink;
import com.madp.domain.scm.domain.vo.PeggingNode;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pegging — 자재 소요가 <b>왜</b> 발생했는지를 역추적할 수 있게 기록한다.
 *
 * <p>MRP 결과만 보면 "볼트 12,000개를 9/10에 발주"라는 숫자만 남는다. 계획자가 실제로 알아야
 * 하는 건 "그 중 8,000개는 A차종 9월 계획에서, 4,000개는 B차종에서 왔다"는 것이다. 납기가
 * 바뀌거나 계획이 취소됐을 때 어느 발주를 얼마나 조정해야 하는지가 여기서 나온다.
 *
 * <p><b>기록 시점이 전부다.</b> BOM을 전개하며 소요량을 합산하는 그 순간에 출처를 남겨야 한다.
 * 합산이 끝나면 12,000이라는 숫자만 남아 어느 상위에서 왔는지 복원할 방법이 없다.
 *
 * <p><b>뿌리까지 올라갈 때는 비율로 배분한다.</b> 이게 Pegging에서 가장 틀리기 쉬운 지점이다.
 * 볼트 100개가 반제품 B에서 왔고, B의 소요 50개가 계획 P1(30)과 P2(20)에서 왔다면,
 * P1에 귀속되는 볼트는 30이 아니라 {@code 100 × 30/50 = 60}이다. 상위 링크의 수량을 그대로
 * 물려주면 조용히 틀린 근거가 만들어진다.
 *
 * <p>DB·Spring 의존이 없다. 누적 결과를 {@code mrp_pegging}에 그대로 쓰면 된다.
 */
public final class PeggingRecorder {

    /** 역추적 깊이 상한. BOM max-depth(20)보다 넉넉하되 손상된 데이터에서 멈추게 한다. */
    private static final int MAX_TRACE_DEPTH = 64;

    private final MrpQuantityPolicy policy;

    /** (출처, 하위 품목) → 누적 기여 수량. 같은 조합이 여러 번 나오면 합산한다. */
    private final Map<LinkKey, BigDecimal> contributions = new LinkedHashMap<>();

    public PeggingRecorder() {
        this(MrpQuantityPolicy.defaults());
    }

    public PeggingRecorder(MrpQuantityPolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy must not be null");
    }

    /**
     * 소요 한 건의 출처를 기록한다. BOM 전개 루프 안에서 호출한다.
     *
     * @param source    이 소요를 만들어낸 상위 노드 (생산계획 또는 상위 품목의 소요)
     * @param component 소요가 발생한 하위 품목 노드
     * @param quantity  이 출처가 기여한 수량. 0 이하면 기록하지 않는다
     */
    public void record(PeggingNode source, PeggingNode component, BigDecimal quantity) {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(component, "component must not be null");
        Objects.requireNonNull(quantity, "quantity must not be null");
        if (quantity.signum() <= 0) {
            return;
        }
        contributions.merge(new LinkKey(source, component), quantity, BigDecimal::add);
    }

    /** 기록된 링크 전체. 삽입 순서(= 전개 순서)를 유지한다. */
    public List<PeggingLink> links() {
        List<PeggingLink> result = new ArrayList<>(contributions.size());
        contributions.forEach((key, qty) ->
                result.add(new PeggingLink(key.source(), key.component(), scaled(qty))));
        return List.copyOf(result);
    }

    /**
     * 이 소요를 만들어낸 <b>직접</b> 출처들. 한 단계만 거슬러 올라간다.
     */
    public List<PeggingLink> directSourcesOf(PeggingNode component) {
        Objects.requireNonNull(component, "component must not be null");
        List<PeggingLink> result = new ArrayList<>();
        contributions.forEach((key, qty) -> {
            if (key.component().equals(component)) {
                result.add(new PeggingLink(key.source(), component, scaled(qty)));
            }
        });
        return List.copyOf(result);
    }

    /**
     * 소요를 <b>최상위 수요까지</b> 거슬러 올라가 추적한다.
     *
     * <p>"이 볼트 발주는 결국 어느 생산계획 때문인가"에 대한 답이다. 중간 품목 노드를 계속
     * 타고 올라가며 기여 수량을 비율로 나누고, 더 이상 상위가 없는 지점만 모은다.
     * 다이아몬드 구조에서 같은 뿌리에 여러 경로로 도달하면 합산된다.
     *
     * @return 최상위 수요 노드 → 귀속 수량. 합계는 원래 소요량과 일치한다
     * @throws IllegalStateException 추적 깊이 상한 초과 (데이터 손상)
     */
    public Map<PeggingNode, BigDecimal> traceToRoots(PeggingNode component) {
        Objects.requireNonNull(component, "component must not be null");

        Map<PeggingNode, List<PeggingLink>> byComponent = indexByComponent();
        Map<PeggingNode, BigDecimal> roots = new LinkedHashMap<>();
        Deque<Trace> stack = new ArrayDeque<>();

        for (PeggingLink link : byComponent.getOrDefault(component, List.of())) {
            stack.push(new Trace(link.source(), link.quantity(), 0));
        }

        while (!stack.isEmpty()) {
            Trace trace = stack.pop();
            if (trace.depth() > MAX_TRACE_DEPTH) {
                throw new IllegalStateException(
                        "pegging trace exceeded depth " + MAX_TRACE_DEPTH + " at " + trace.node());
            }

            PeggingNode node = trace.node();
            if (node.isDemandRoot()) {
                roots.merge(node, trace.quantity(), BigDecimal::add);
                continue;
            }

            List<PeggingLink> upstream = byComponent.get(node);
            if (upstream == null || upstream.isEmpty()) {
                // 상위 기록이 없으면 여기가 사실상 뿌리다. 정보를 버리지 않는다.
                roots.merge(node, trace.quantity(), BigDecimal::add);
                continue;
            }

            BigDecimal upstreamTotal = total(upstream);
            for (PeggingLink link : upstream) {
                stack.push(new Trace(
                        link.source(),
                        allocate(trace.quantity(), link.quantity(), upstreamTotal),
                        trace.depth() + 1));
            }
        }
        return Map.copyOf(roots);
    }

    /**
     * 기여 비율만큼 나눈다. 나누기 전에 곱해 정밀도 손실을 줄인다.
     */
    private BigDecimal allocate(BigDecimal quantity, BigDecimal share, BigDecimal total) {
        if (total.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return quantity.multiply(share)
                .divide(total, policy.calculationScale(), policy.roundingMode());
    }

    private static BigDecimal total(List<PeggingLink> links) {
        BigDecimal sum = BigDecimal.ZERO;
        for (PeggingLink link : links) {
            sum = sum.add(link.quantity());
        }
        return sum;
    }

    private Map<PeggingNode, List<PeggingLink>> indexByComponent() {
        Map<PeggingNode, List<PeggingLink>> index = new HashMap<>();
        contributions.forEach((key, qty) -> index
                .computeIfAbsent(key.component(), k -> new ArrayList<>())
                .add(new PeggingLink(key.source(), key.component(), scaled(qty))));
        return index;
    }

    /**
     * 이 소요에 기록된 총 기여 수량.
     *
     * <p>총소요량과 일치해야 한다. 어긋나면 전개 도중 기록이 빠진 것이므로,
     * 배치 검증에서 이 값을 대조한다.
     */
    public BigDecimal totalPeggedQuantity(PeggingNode component) {
        BigDecimal sum = BigDecimal.ZERO;
        for (Map.Entry<LinkKey, BigDecimal> entry : contributions.entrySet()) {
            if (entry.getKey().component().equals(component)) {
                sum = sum.add(entry.getValue());
            }
        }
        return scaled(sum);
    }

    public int linkCount() {
        return contributions.size();
    }

    public boolean isEmpty() {
        return contributions.isEmpty();
    }

    private BigDecimal scaled(BigDecimal value) {
        return value.setScale(policy.calculationScale(), policy.roundingMode());
    }

    private record LinkKey(PeggingNode source, PeggingNode component) {
    }

    private record Trace(PeggingNode node, BigDecimal quantity, int depth) {
    }
}
