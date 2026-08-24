package com.madp.domain.master.infrastructure.adapter;

import com.madp.common.api.BomQueryPort;
import com.madp.common.api.dto.BomComponent;
import com.madp.common.api.dto.BomEdge;
import com.madp.domain.master.infrastructure.persistence.BomGraphQueryDsl;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * {@link BomQueryPort}의 master 측 구현. 9월 분리 시 Read-Model 조회로 교체된다.
 */
@Component
@Transactional(readOnly = true)
public class BomQueryAdapter implements BomQueryPort {

    private final BomGraphQueryDsl graphQuery;

    public BomQueryAdapter(BomGraphQueryDsl graphQuery) {
        this.graphQuery = graphQuery;
    }

    @Override
    public List<BomEdge> findAllActiveEdges() {
        return graphQuery.findAllActiveEdges();
    }

    @Override
    public List<BomComponent> findAllComponents() {
        return graphQuery.findAllComponents();
    }

    @Override
    public List<Long> findAllItemIdsInBom() {
        return graphQuery.findAllItemIdsInBom();
    }
}
