package com.madp.domain.production.domain.service;

import com.madp.domain.production.domain.vo.SequenceCandidate;
import com.madp.domain.production.domain.vo.SequenceResult;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedList;
import java.util.List;
import java.util.Objects;

/**
 * 생산순서 결정. <b>JD 첫 줄이 요구하는 기능이다.</b>
 *
 * <h2>두 목표가 충돌한다</h2>
 * <ul>
 *   <li><b>EDD</b>(Earliest Due Date) — 납기 빠른 것부터. 지키지 않으면 납기를 놓친다</li>
 *   <li><b>셋업 그룹핑</b> — 같은 {@code setupGroup}을 붙여 배치. 도장 라인에서 색을
 *       바꿀 때마다 세척과 대기가 붙으므로, 전환 횟수가 곧 손실 시간이다</li>
 * </ul>
 *
 * <p>순수 EDD로 세우면 셋업이 최대가 되고, 순수 그룹핑으로 세우면 <b>셋업은 줄지만
 * 납기를 놓친다.</b> 둘 중 하나만 택하는 것은 답이 아니다.
 *
 * <h2>제한된 앞보기로 절충한다</h2>
 * EDD 순서를 기본으로 두고, <b>앞에서 {@code lookahead}개 이내</b>에 현재 셋업 그룹과
 * 같은 건이 있으면 그것을 먼저 꺼낸다. 없으면 그냥 맨 앞을 꺼낸다.
 *
 * <pre>
 *   EDD 순서   : [RED, BLUE, RED, BLUE, RED]      셋업 전환 4회
 *   lookahead 3: [RED, RED, BLUE, BLUE, RED]      셋업 전환 2회
 * </pre>
 *
 * <p><b>{@code lookahead}가 곧 납기 양보의 상한이다.</b> 무제한이면 같은 색을 전부
 * 몰아 셋업 0회를 만들 수 있지만, 그건 납기가 늦은 건을 한없이 뒤로 미룬 결과다.
 * 창을 좁게 두면 EDD가 지켜지고, 넓히면 셋업이 줄어든다 — 이 값이 그 저울이다.
 *
 * <p>Spring도 DB도 모른다. 순서 규칙은 인프라 없이 검증되어야 한다.
 */
public final class ProductionSequencer {

    /**
     * 앞보기 창의 기본값.
     *
     * <p>5로 잡은 이유는 「기능정의서」의 "10대 중 최대 4대" 같은 규칙이 10 단위 창을
     * 전제하기 때문이다. 그 절반이면 납기를 크게 흔들지 않으면서 인접 전환을 걷어낸다.
     */
    public static final int DEFAULT_LOOKAHEAD = 5;

    private final int lookahead;

    public ProductionSequencer() {
        this(DEFAULT_LOOKAHEAD);
    }

    public ProductionSequencer(int lookahead) {
        if (lookahead < 1) {
            throw new IllegalArgumentException("lookahead must be at least 1: " + lookahead);
        }
        this.lookahead = lookahead;
    }

    /**
     * 순서를 정한다.
     *
     * @param candidates 대상. 원본을 바꾸지 않는다
     * @param targetDate 이 날짜의 라인 큐를 세운다. 납기가 이보다 이른 건은 지연분이다
     */
    public SequenceResult sequence(List<SequenceCandidate> candidates, LocalDate targetDate) {
        Objects.requireNonNull(candidates, "candidates must not be null");
        Objects.requireNonNull(targetDate, "targetDate must not be null");

        if (candidates.isEmpty()) {
            return SequenceResult.empty(targetDate);
        }

        LinkedList<SequenceCandidate> queue = new LinkedList<>(byEarliestDueDate(candidates));
        List<SequenceCandidate> ordered = new ArrayList<>(candidates.size());

        String currentGroup = null;
        int setupChanges = 0;
        int pulledForward = 0;

        while (!queue.isEmpty()) {
            int picked = pickIndex(queue, currentGroup);
            SequenceCandidate next = queue.remove(picked);

            if (picked > 0) {
                pulledForward++;
            }
            if (currentGroup != null && !sameGroup(currentGroup, next.setupGroup())) {
                setupChanges++;
            }
            currentGroup = next.setupGroup();
            ordered.add(next);
        }

        return new SequenceResult(targetDate, ordered, setupChanges,
                setupChangesInEddOrder(candidates), pulledForward);
    }

    /**
     * 다음에 꺼낼 위치.
     *
     * <p>창 안에서 <b>가장 앞에 있는</b> 같은 그룹을 고른다. 뒤쪽 것을 고르면 그 사이의
     * 납기가 더 이른 건들이 한꺼번에 밀린다.
     */
    private int pickIndex(List<SequenceCandidate> queue, String currentGroup) {
        if (currentGroup == null) {
            return 0;
        }
        int limit = Math.min(lookahead, queue.size());
        for (int i = 0; i < limit; i++) {
            if (sameGroup(currentGroup, queue.get(i).setupGroup())) {
                return i;
            }
        }
        return 0;
    }

    /**
     * EDD 정렬.
     *
     * <p>납기가 같으면 품목 ID로 잇는다. <b>순서가 결정적이어야</b> 같은 입력에서 같은
     * 결과가 나오고, 셋업 전환 감소를 Before/After로 비교할 수 있다.
     */
    private static List<SequenceCandidate> byEarliestDueDate(List<SequenceCandidate> source) {
        return source.stream()
                .sorted(Comparator.comparing(SequenceCandidate::dueDate)
                        .thenComparingLong(SequenceCandidate::itemId)
                        .thenComparingLong(SequenceCandidate::productionPlanId))
                .toList();
    }

    /**
     * 그룹핑을 하지 않았을 때의 셋업 전환 횟수. <b>개선 폭의 기준선이다.</b>
     *
     * <p>이 값이 없으면 "셋업을 줄였다"는 주장에 근거가 없다.
     */
    private static int setupChangesInEddOrder(List<SequenceCandidate> candidates) {
        List<SequenceCandidate> edd = byEarliestDueDate(candidates);
        int changes = 0;
        String previous = null;

        for (SequenceCandidate candidate : edd) {
            if (previous != null && !sameGroup(previous, candidate.setupGroup())) {
                changes++;
            }
            previous = candidate.setupGroup();
        }
        return changes;
    }

    /**
     * 셋업 그룹 비교.
     *
     * <p>{@code null}은 <b>"그룹이 지정되지 않았다"</b>는 뜻이고, 서로 다른 것으로 본다.
     * 미지정끼리 묶어봐야 실제로 같은 셋업이라는 보장이 없는데, 같다고 보면 전환이
     * 필요한 지점을 놓친다.
     */
    private static boolean sameGroup(String left, String right) {
        return left != null && left.equals(right);
    }

    public int lookahead() {
        return lookahead;
    }
}
