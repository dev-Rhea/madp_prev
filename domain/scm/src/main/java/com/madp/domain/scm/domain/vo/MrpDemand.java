package com.madp.domain.scm.domain.vo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 특정 품목·소요일에 누적된 수요.
 *
 * <p><b>총소요와 스크랩반영을 따로 들고 다닌다.</b> 결과 행이 둘을 모두 노출해야
 * 검산이 가능한데, 스크랩은 BOM 간선에서 붙으므로 전개 시점에 이미 섞여버린다.
 * 합산할 때부터 두 값을 나눠 쌓아야 나중에 분리할 수 있다.
 *
 * @param gross        스크랩을 붙이기 전 소요량
 * @param scrapAdjusted 스크랩을 반영한 소요량
 */
public record MrpDemand(BigDecimal gross, BigDecimal scrapAdjusted) {

    public static final MrpDemand ZERO = new MrpDemand(BigDecimal.ZERO, BigDecimal.ZERO);

    public MrpDemand {
        Objects.requireNonNull(gross, "gross must not be null");
        Objects.requireNonNull(scrapAdjusted, "scrapAdjusted must not be null");
    }

    /** 스크랩이 없는 수요 — 최상위 생산계획이 여기 해당한다. */
    public static MrpDemand of(BigDecimal quantity) {
        return new MrpDemand(quantity, quantity);
    }

    public MrpDemand plus(MrpDemand other) {
        return new MrpDemand(gross.add(other.gross), scrapAdjusted.add(other.scrapAdjusted));
    }

    /** 품목·소요일 조합. 같은 자재라도 날짜가 다르면 별개의 소요다. */
    public record Key(long itemId, LocalDate requireDate) {

        public Key {
            Objects.requireNonNull(requireDate, "requireDate must not be null");
        }
    }
}
