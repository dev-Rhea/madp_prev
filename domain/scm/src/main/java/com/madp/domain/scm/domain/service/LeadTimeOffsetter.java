package com.madp.domain.scm.domain.service;

import com.madp.common.api.calendar.WorkingDayCalculator;
import com.madp.domain.scm.domain.vo.MrpExceptionCode;
import com.madp.domain.scm.domain.vo.OrderType;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Lead Time Offsetting — 소요일로부터 발주 착수일을 역산한다.
 *
 * <pre>
 *   require_date = 9/15, lead_time = 3 가동일
 *
 *   가동일:  9/10  9/11  9/12  9/15
 *            └─3─┘ └─2─┘ └─1─┘   ↑ 소요일 (제외)
 *   order_release_date = 9/10
 * </pre>
 *
 * <p><b>WO는 가동일, PO는 달력일.</b> {@link OrderType}이 그 분기를 들고 있다.
 *
 * <p><b>과거로 나온 발주일을 오늘로 당기지 않는다.</b> 이미 늦었다는 사실 자체가 정보다.
 * 임의로 보정하면 실현 불가능한 계획이 실현 가능한 것처럼 보인다. 날짜는 그대로 두고
 * {@link MrpExceptionCode#ERR_SC_901}만 붙여 계획자가 판단하게 한다.
 *
 * <p><b>리드타임이 비어 있으면 예외를 던지지 않고 skip 결과를 돌려준다.</b> 품목 하나의
 * 기준정보 누락으로 50만 건짜리 배치를 세울 이유가 없다. ERR_SC_904(ERROR)로 기록되고
 * 배치는 {@code COMPLETED_WITH_ERROR}로 끝난다.
 *
 * <p>반면 캘린더 미등록(ERR_PP_006)·역산 한계 초과(ERR_PP_007)는 그대로 전파시킨다.
 * 이건 품목 데이터 문제가 아니라 <b>모든 품목에 영향을 주는 설정 문제</b>라, 조용히 넘기면
 * 결과 전체가 조용히 틀린다.
 */
public final class LeadTimeOffsetter {

    private final WorkingDayCalculator workingDayCalculator;

    /**
     * 역산이 닿을 수 있는 가장 먼 과거까지의 달력일 수. 캘린더를 이만큼 앞에서부터 적재해야 한다.
     *
     * <p>가장 깊은 경로는 레벨마다 리드타임을 한 번씩 거슬러 오른다 — 레벨 0~{@code maxLevel}이면
     * {@code maxLevel + 1}번. 리드타임은 가동일이라 주말·휴일만큼 달력일이 늘어나므로 2배로 잡는다.
     *
     * <p>고정 180일로 적재하던 때, 품목 10만·레벨 4·최대 리드타임 59일 데이터에서 발주일이
     * 적재 구간 앞으로 나가 MRP 전체가 {@code CalendarException}으로 죽었다. DB에는 캘린더가
     * 충분히 있었다. 필요한 구간은 데이터가 정한다.
     */
    public static int requiredLookbackDays(int maxLevel, int maxLeadTimeDays) {
        return (Math.max(0, maxLevel) + 1) * Math.max(0, maxLeadTimeDays) * 2;
    }

    public LeadTimeOffsetter(WorkingDayCalculator workingDayCalculator) {
        this.workingDayCalculator =
                Objects.requireNonNull(workingDayCalculator, "workingDayCalculator must not be null");
    }

    /**
     * @param requireDate  소요일. 이 날 <b>시작 시점</b>에 자재가 있어야 한다
     * @param leadTimeDays 리드타임. {@code null}이거나 음수면 ERR_SC_904로 skip
     * @param orderType    WO(가동일) / PO(달력일)
     * @param today        오늘. 발주일이 과거인지 판정하는 기준. 호출자가 Plant 로컬 기준으로 넘긴다
     */
    public LeadTimeOffsetResult offsetBackward(
            LocalDate requireDate, Integer leadTimeDays, OrderType orderType, LocalDate today) {

        Objects.requireNonNull(requireDate, "requireDate must not be null");
        Objects.requireNonNull(orderType, "orderType must not be null");
        Objects.requireNonNull(today, "today must not be null");

        if (leadTimeDays == null || leadTimeDays < 0) {
            return LeadTimeOffsetResult.skipped(MrpExceptionCode.ERR_SC_904);
        }

        LocalDate orderReleaseDate = resolve(requireDate, leadTimeDays, orderType);

        List<MrpExceptionCode> exceptions = new ArrayList<>(1);
        if (orderReleaseDate.isBefore(today)) {
            exceptions.add(MrpExceptionCode.ERR_SC_901);
        }
        return LeadTimeOffsetResult.resolved(orderReleaseDate, exceptions);
    }

    private LocalDate resolve(LocalDate requireDate, int leadTimeDays, OrderType orderType) {
        if (leadTimeDays == 0) {
            // 당일 조달 가능으로 해석한다. 소요일이 비가동일이어도 보정하지 않는다 —
            // 그 판단은 생산계획이 이미 내렸고, 여기서 다시 손대면 계획과 어긋난다.
            return requireDate;
        }
        return switch (orderType) {
            case WO -> workingDayCalculator.minusWorkingDays(requireDate, leadTimeDays);
            case PO -> requireDate.minusDays(leadTimeDays);
        };
    }
}
