package com.madp.domain.production.domain.service;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;

/**
 * 순번 간격 채번.
 *
 * <h2>왜 1, 2, 3이 아니라 1000, 2000, 3000인가</h2>
 * 연속 번호를 쓰면 <b>가운데에 하나를 끼우는 순간 뒤쪽 전부를 다시 매겨야 한다.</b>
 * 하루 480대 라인에서 한 건을 옮기려고 479건을 UPDATE하는 셈이고, 그 사이 다른
 * 사용자의 수정과 겹치면 낙관적 락 충돌이 무더기로 난다.
 *
 * <p>간격을 두면 <b>인접 두 항목의 중간값</b> 하나만 쓰면 된다.
 *
 * <pre>
 *   1000  2000  3000        3000과 4000 사이로 옮긴다
 *   1000  2000  3500  4000  ← 한 행만 UPDATE
 * </pre>
 *
 * <h2>간격은 언젠가 소진된다</h2>
 * 같은 자리에 계속 끼우면 1000 → 1500 → 1250 → 1125 … 로 좁아지다 결국 인접한 두
 * 정수 사이에 넣어야 하는 순간이 온다. 그때는 <b>조용히 같은 번호를 만들지 않고</b>
 * {@code ERR_PP_025}로 끊고 재채번을 요구한다 — 순번이 겹치면 순서라는 개념이 사라진다.
 *
 * <p>{@code GAP}이 1000이면 같은 자리에 약 10번(2^10 = 1024) 끼울 수 있다. 실무에서
 * 한 자리를 열 번 넘게 조정하는 일은 드물고, 그때는 재채번이 맞는 대응이다.
 */
public final class SequenceNumbering {

    /** 채번 간격. 같은 자리에 약 10번 끼울 수 있는 여유다. */
    public static final long GAP = 1000L;

    /** 첫 번호. 0이 아니라 GAP에서 시작해 <b>맨 앞에 끼울 자리</b>를 남긴다. */
    public static final long FIRST = GAP;

    private SequenceNumbering() {
    }

    /**
     * {@code index}번째(0부터) 항목의 초기 순번.
     */
    public static long initial(int index) {
        if (index < 0) {
            throw new IllegalArgumentException("index must not be negative: " + index);
        }
        return FIRST + (long) index * GAP;
    }

    /**
     * 두 항목 사이에 끼울 번호.
     *
     * <p>맨 앞으로 옮기려면 {@code previous}에 0을, 맨 뒤로 옮기려면 {@code next}에
     * {@code null}을 넘긴다.
     *
     * @param previous 앞 항목의 순번. 맨 앞이면 0
     * @param next     뒤 항목의 순번. 맨 뒤면 null
     * @throws BusinessException 사이에 넣을 정수가 없음 (ERR_PP_025)
     */
    public static long between(long previous, Long next) {
        if (next == null) {
            return previous + GAP;
        }
        if (previous >= next) {
            throw new IllegalArgumentException(
                    "previous must be less than next: " + previous + " >= " + next);
        }
        // 두 수가 붙어 있으면 사이에 정수가 없다. 반올림으로 한쪽과 같은 값을 만들면
        // 순번이 겹쳐 순서가 무너지므로, 만들지 않고 끊는다
        if (next - previous <= 1) {
            throw new BusinessException(ErrorCode.ERR_PP_025)
                    .with("previous", previous)
                    .with("next", next)
                    .with("action", "renumber the line's orders for this date");
        }
        return previous + (next - previous) / 2;
    }

    /**
     * 남은 삽입 여유. 화면이 "곧 재채번이 필요하다"를 미리 알릴 근거다.
     *
     * @return 이 틈에 앞으로 몇 번 더 끼울 수 있는지 (근사)
     */
    public static int remainingInsertions(long previous, Long next) {
        if (next == null) {
            return Integer.MAX_VALUE;
        }
        long gap = next - previous;
        int count = 0;
        while (gap > 1) {
            gap /= 2;
            count++;
        }
        return count;
    }
}
