package com.madp.domain.master.domain.repository;

import com.madp.domain.master.domain.entity.Item;

import java.util.List;
import java.util.Optional;

/**
 * 품목 저장소. <b>인터페이스는 domain에, 구현은 infrastructure에</b> 둔다.
 *
 * <p>도메인이 Spring Data에 직접 묶이지 않게 하는 최소한의 장치다. 9월 서비스 분리 때
 * 이 인터페이스는 그대로 이동하고 구현만 갈아끼운다.
 *
 * <p>조회 메서드는 전부 <b>삭제되지 않은 품목만</b> 대상으로 한다. 논리 삭제를 쓰는 이상
 * 매 쿼리에 조건을 다는 것을 잊기 쉬우므로 저장소 계약에 못박아둔다.
 */
public interface ItemRepository {

    Item save(Item item);

    /**
     * 저장하고 바로 flush한다. 낙관적 락 버전이 이 호출 뒤에야 올라간다 —
     * 버전을 실어 이벤트를 내보내려면 이걸 써야 한다.
     */
    Item saveAndFlush(Item item);

    /** 삭제되지 않은 품목만. */
    Optional<Item> findById(Long id);

    /** 삭제되지 않은 품목만. */
    Optional<Item> findByItemCode(String itemCode);

    /** 논리 삭제 여부와 무관하게 조회한다. 코드 중복 검사용. */
    boolean existsByItemCode(String itemCode);

    List<Item> findAllByIdIn(List<Long> ids);
}
