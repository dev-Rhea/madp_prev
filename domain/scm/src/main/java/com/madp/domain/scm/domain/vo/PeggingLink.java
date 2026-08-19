package com.madp.domain.scm.domain.vo;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * "이 소요는 저기서 왔다"는 기록 한 줄. {@code mrp_pegging} 한 행에 대응한다.
 *
 * <p><b>수량이 함께 있어야 한다.</b> 링크만 있으면 "관련은 있다"까지만 알 수 있다.
 * 기여 수량이 있어야 부분 취소나 납기 조정 시 어느 발주를 얼마나 줄일지 판단할 수 있다.
 *
 * @param source    소요를 만들어낸 쪽
 * @param component 소요가 발생한 하위 품목 노드
 * @param quantity  이 출처가 기여한 수량
 */
public record PeggingLink(PeggingNode source, PeggingNode component, BigDecimal quantity) {

    public PeggingLink {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(component, "component must not be null");
        Objects.requireNonNull(quantity, "quantity must not be null");
        if (component.type() != PeggingSourceType.ITEM) {
            throw new IllegalArgumentException("component must be an item node: " + component);
        }
    }
}
