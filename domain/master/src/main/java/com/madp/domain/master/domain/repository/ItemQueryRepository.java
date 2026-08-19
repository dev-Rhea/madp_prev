package com.madp.domain.master.domain.repository;

import com.madp.domain.master.domain.entity.Item;
import com.madp.domain.master.domain.vo.ItemSearchCondition;

import java.util.List;

/**
 * 품목 동적 조회. Querydsl 구현체가 infrastructure에 있다.
 *
 * <p>Spring Data 메서드 이름 규칙으로는 조건 조합이 늘어날수록 메서드가 폭증한다.
 * 조건 3개면 조합이 8가지다. 동적 쿼리는 이쪽으로 분리한다.
 */
public interface ItemQueryRepository {

    /**
     * @param condition 조건. null 필드는 무시된다
     * @param offset    건너뛸 건수
     * @param limit     최대 반환 건수
     */
    List<Item> search(ItemSearchCondition condition, long offset, int limit);

    long countBy(ItemSearchCondition condition);
}
