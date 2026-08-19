package com.madp.domain.master.infrastructure.persistence;

import com.madp.domain.master.domain.entity.Bom;
import com.madp.domain.master.domain.repository.BomRepository;
import com.madp.domain.master.domain.vo.BomComponentView;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class BomRepositoryAdapter implements BomRepository {

    private final BomJpaRepository jpaRepository;
    private final BomQueryDsl queryDsl;

    public BomRepositoryAdapter(BomJpaRepository jpaRepository, BomQueryDsl queryDsl) {
        this.jpaRepository = jpaRepository;
        this.queryDsl = queryDsl;
    }

    @Override
    public List<Bom> saveAll(List<Bom> boms) {
        return jpaRepository.saveAll(boms);
    }

    @Override
    public List<Long> findChildItemIds(long parentItemId) {
        return jpaRepository.findChildItemIds(parentItemId);
    }

    @Override
    public List<Long> findParentItemIds(long childItemId) {
        return jpaRepository.findParentItemIds(childItemId);
    }

    @Override
    public List<BomComponentView> findComponents(long parentItemId) {
        return queryDsl.findComponents(parentItemId);
    }

    @Override
    public List<BomComponentView> findParents(long childItemId) {
        return queryDsl.findParents(childItemId);
    }

    @Override
    public boolean isUsedAsComponent(long itemId) {
        return jpaRepository.existsByChildItemIdAndActiveTrue(itemId);
    }

    @Override
    public boolean existsByParentAndChild(long parentItemId, long childItemId) {
        return jpaRepository.existsByParentItemIdAndChildItemIdAndActiveTrue(parentItemId, childItemId);
    }
}
