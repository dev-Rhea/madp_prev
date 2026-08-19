package com.madp.domain.scm.domain.vo;

/**
 * 조달 유형. <b>리드타임을 어느 달력으로 해석할지</b>를 결정한다.
 *
 * <p>이 구분이 Lead Time Offsetting의 전부다. 놓치면 두 방향 모두로 틀린다 —
 * 구매를 가동일로 보면 발주일이 실제보다 이르게(과도하게 보수적으로) 나오고,
 * 생산을 달력일로 보면 연휴가 낀 구간에서 납기를 놓친다.
 */
public enum OrderType {

    /** Work Order — 사내 생산. 공장이 쉬면 생산도 멈추므로 <b>가동일</b> 기준. */
    WO(DayBasis.WORKING_DAY),

    /** Purchase Order — 외부 구매. 공급업체·운송은 우리 캘린더와 무관하므로 <b>달력일</b> 기준. */
    PO(DayBasis.CALENDAR_DAY);

    private final DayBasis dayBasis;

    OrderType(DayBasis dayBasis) {
        this.dayBasis = dayBasis;
    }

    public DayBasis dayBasis() {
        return dayBasis;
    }

    /** {@code madp.scm.mrp.lead-time.*-basis} 설정과 대응한다. */
    public enum DayBasis {
        WORKING_DAY,
        CALENDAR_DAY
    }
}
