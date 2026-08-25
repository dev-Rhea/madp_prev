package com.madp.domain.scm.domain.vo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * 자재 공급 위험 한 줄. {@code mrp_result} 한 행에서 파생된다.
 *
 * <p><b>테이블이 아니라 파생값이다.</b> ERD가 supply_risk를 뷰로 시작하라고 한 이유는
 * 여기 담긴 것이 전부 MRP 결과에 이미 있기 때문이다. 별도 테이블로 복제하면 MRP를 다시
 * 돌릴 때마다 동기화 대상이 하나 더 생긴다.
 *
 * <h2>저장된 risk_level을 그대로 쓰지 않는 이유</h2>
 * {@code mrp_result.risk_level}은 <b>그 회차를 돌린 날</b> 기준으로 굳어 있다. 회차 비교가
 * 성립하려면 그래야 한다. 하지만 계획자가 위험도 화면에서 묻는 것은 다른 질문이다 —
 * <b>"지금 발주해도 늦는가"</b>. 사흘 전에 MEDIUM이던 건은 오늘 HIGH일 수 있다.
 *
 * <p>그래서 판정 재료({@code orderReleaseDate}, {@code onHand}, {@code safetyStock})는
 * 행에 이미 다 있으므로, 조회 시점의 오늘로 다시 낸다. 저장값은 감사용으로 그대로 두고
 * 건드리지 않는다.
 *
 * @param assessedRisk 조회 시점 기준 위험도
 * @param recordedRisk 계산 시점에 굳은 위험도. 둘이 다르면 그 사이에 시간이 흘렀다는 뜻이다
 */
public record SupplyRisk(
        long itemId,
        String itemCode,
        String itemType,
        LocalDate requireDate,
        LocalDate orderReleaseDate,
        OrderType orderType,
        Integer leadTimeDays,
        BigDecimal netRequirement,
        BigDecimal plannedOrderQty,
        BigDecimal onHand,
        BigDecimal safetyStock,
        RiskLevel assessedRisk,
        RiskLevel recordedRisk) {

    public SupplyRisk {
        Objects.requireNonNull(requireDate, "requireDate must not be null");
        Objects.requireNonNull(assessedRisk, "assessedRisk must not be null");
    }

    /**
     * 발주까지 남은 일수. 음수면 이미 지났다.
     *
     * <p>달력일이다. 가동일로 세면 "며칠 남았나"라는 질문의 답이 공장 캘린더에 따라
     * 달라지는데, 이 화면이 답해야 하는 것은 그게 아니다.
     *
     * @return 발주일을 산출하지 못한 줄이면 null
     */
    public Long daysUntilRelease(LocalDate today) {
        return orderReleaseDate == null
                ? null
                : ChronoUnit.DAYS.between(today, orderReleaseDate);
    }

    /** 현재고가 안전재고에 못 미치는가. HIGH 판정의 두 번째 조건이다. */
    public boolean belowSafetyStock() {
        return safetyStock != null && safetyStock.signum() > 0
                && onHand != null && onHand.compareTo(safetyStock) < 0;
    }

    /**
     * 계산 이후 위험도가 올라갔는가.
     *
     * <p>화면에서 "이 건은 계획을 세운 뒤 상황이 나빠졌다"를 표시할 근거다.
     * 저장값을 그냥 보여줬다면 알 수 없는 사실이다.
     */
    public boolean escalated() {
        return assessedRisk.isMoreSevereThan(recordedRisk);
    }
}
