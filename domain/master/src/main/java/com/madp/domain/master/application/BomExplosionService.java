package com.madp.domain.master.application;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.domain.master.api.dto.BomTreeResponse;
import com.madp.domain.master.domain.repository.BomRepository;
import com.madp.domain.master.domain.repository.ItemRepository;
import com.madp.domain.master.domain.service.BomDepthExceededException;
import com.madp.domain.master.domain.service.BomExplosionTooLargeException;
import com.madp.domain.master.domain.service.BomTreeAssembler;
import com.madp.domain.master.domain.vo.BomComponentView;
import com.madp.domain.master.domain.vo.BomTreeNode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.function.Supplier;

/**
 * BOM 정전개 / 역전개.
 *
 * <p><b>지금은 레벨별 조회다.</b> 조립기가 하위를 요청할 때마다 쿼리가 한 번 나간다.
 * 깊이가 얕으면 견딜 만하지만, 넓은 트리에서는 호출 수가 노드 수만큼 늘어난다.
 * 8/28에 재귀 CTE 한 방으로 바꾸고 EXPLAIN ANALYZE Before/After를 남긴다 —
 * <b>여기가 그 측정의 "Before"다.</b>
 *
 * <p>조립 로직 자체는 {@link BomTreeAssembler}(순수)에 있어 DB 없이 검증된다.
 * 쿼리를 CTE로 바꿔도 조립기는 손대지 않는다.
 */
@Service
@Transactional(readOnly = true)
public class BomExplosionService {

    private final BomRepository bomRepository;
    private final ItemRepository itemRepository;
    private final BomTreeAssembler assembler;

    public BomExplosionService(BomRepository bomRepository,
                               ItemRepository itemRepository,
                               BomTreeAssembler assembler) {
        this.bomRepository = bomRepository;
        this.itemRepository = itemRepository;
        this.assembler = assembler;
    }

    /** 정전개 — 하위 트리. */
    public BomTreeResponse explode(long itemId, Integer maxLevel) {
        requireItemExists(itemId);
        List<BomTreeNode> tree = guarded(() ->
                assembler.explode(itemId, bomRepository::findComponents, maxLevel));
        return BomTreeResponse.of(itemId, tree, assembler.flattenTotals(tree));
    }

    /**
     * 역전개 (Where-used) — 상위 추적.
     *
     * <p>단종·설계 변경의 영향도 조회다. 인덱스 idx_bom_child가 없으면 풀스캔이 된다.
     */
    public BomTreeResponse whereUsed(long itemId, Integer maxLevel) {
        requireItemExists(itemId);
        List<BomTreeNode> tree = guarded(() ->
                assembler.whereUsed(itemId, bomRepository::findParents, maxLevel));
        return BomTreeResponse.of(itemId, tree, assembler.flattenTotals(tree));
    }

    /** 직속 구성만. */
    public List<BomComponentView> findComponents(long itemId) {
        requireItemExists(itemId);
        return bomRepository.findComponents(itemId);
    }

    private List<BomTreeNode> guarded(Supplier<List<BomTreeNode>> action) {
        try {
            return action.get();
        } catch (BomDepthExceededException e) {
            throw new BusinessException(ErrorCode.from(e.errorCode()))
                    .with("maxDepth", e.maxDepth())
                    .with("itemId", e.itemIdAtLimit());
        } catch (BomExplosionTooLargeException e) {
            throw new BusinessException(ErrorCode.from(e.errorCode()))
                    .with("maxRows", e.maxRows());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, e.getMessage()).onField("maxLevel");
        }
    }

    private void requireItemExists(long itemId) {
        if (itemRepository.findById(itemId).isEmpty()) {
            throw new BusinessException(ErrorCode.ERR_SC_001).with("itemId", itemId);
        }
    }
}
