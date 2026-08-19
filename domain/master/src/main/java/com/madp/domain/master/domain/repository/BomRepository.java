package com.madp.domain.master.domain.repository;

import com.madp.domain.master.domain.entity.Bom;
import com.madp.domain.master.domain.vo.BomComponentView;

import java.util.List;

/**
 * BOM 저장소. 조회는 전부 <b>활성 구성만</b> 대상으로 한다.
 */
public interface BomRepository {

    List<Bom> saveAll(List<Bom> boms);

    /** 직속 하위 품목 ID만. {@code BomCycleValidator}가 이 경로로 그래프를 탐색한다. */
    List<Long> findChildItemIds(long parentItemId);

    /** 직속 상위 품목 ID만. 역전개와 "사용 중" 판정에 쓴다. */
    List<Long> findParentItemIds(long childItemId);

    /** 직속 구성 + 품목 정보. 정전개용. */
    List<BomComponentView> findComponents(long parentItemId);

    /** 직속 상위 + 품목 정보. 역전개용. */
    List<BomComponentView> findParents(long childItemId);

    /** 이 품목이 어딘가의 구성품으로 쓰이는지. ERR_SC_006 판정. */
    boolean isUsedAsComponent(long itemId);

    boolean existsByParentAndChild(long parentItemId, long childItemId);
}
