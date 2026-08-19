package com.madp.common.api.dto;

import java.math.BigDecimal;

/**
 * 도메인 간에 오가는 라인 정보.
 *
 * <p>production이 CAPA 초과(ERR_PP_014)를 판정하고 생산순서가 셋업 그룹핑에 쓴다.
 *
 * @param dailyCapacity 일일 생산능력. null이면 무한 능력으로 본다
 */
public record LineInfo(
        long lineId,
        Long plantId,
        String lineCode,
        String name,
        BigDecimal dailyCapacity,
        String setupGroup,
        boolean active) {

    public boolean hasCapacity() {
        return dailyCapacity != null && dailyCapacity.signum() > 0;
    }

    /** 초과 여부. 같으면 초과가 아니다. */
    public boolean exceedsCapacity(BigDecimal plannedQty) {
        return hasCapacity() && plannedQty != null && plannedQty.compareTo(dailyCapacity) > 0;
    }
}
