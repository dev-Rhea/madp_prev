package com.madp.domain.master.domain.vo;

import com.madp.domain.master.domain.entity.ItemType;

/**
 * 품목 동적 조회 조건. 전부 nullable이며 null인 항목은 조건에서 빠진다.
 *
 * @param itemType 품목 유형
 * @param keyword  코드 또는 이름 부분 일치
 * @param plantId  공장
 */
public record ItemSearchCondition(ItemType itemType, String keyword, Long plantId) {

    public static ItemSearchCondition empty() {
        return new ItemSearchCondition(null, null, null);
    }

    public boolean hasKeyword() {
        return keyword != null && !keyword.isBlank();
    }
}
