package com.madp.common.api;

import com.madp.common.api.dto.ItemInfo;

import java.util.List;
import java.util.Optional;

/**
 * 품목 조회 Port. master 외의 도메인이 품목을 읽는 유일한 통로다.
 *
 * <p>demand는 수요계획 등록 시 품목 존재를, scm은 MRP 계산 시 리드타임·Lot Sizing을
 * 알아야 한다. 그렇다고 master를 직접 참조하면 9월 분리 시 순환 의존이 된다.
 *
 * <p>9월에는 구현체가 Feign Client 또는 Read-Model 조회로 바뀐다. 소비 측은 그대로다.
 */
public interface ItemQueryPort {

    /** 삭제되지 않은 품목만. */
    Optional<ItemInfo> findById(long itemId);

    /**
     * 여러 건을 한 번에. <b>MRP가 품목별로 단건 조회하면 그것이 곧 N+1이다.</b>
     *
     * @return 존재하는 것만. 요청 수와 결과 수가 다를 수 있다
     */
    List<ItemInfo> findAllByIds(List<Long> itemIds);

    /** 존재 확인만 필요할 때. 전체를 실어 오지 않는다. */
    boolean exists(long itemId);
}
