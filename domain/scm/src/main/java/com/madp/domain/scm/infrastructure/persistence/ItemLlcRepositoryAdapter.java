package com.madp.domain.scm.infrastructure.persistence;

import com.madp.domain.scm.domain.entity.ItemLlc;
import com.madp.domain.scm.domain.repository.ItemLlcRepository;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class ItemLlcRepositoryAdapter implements ItemLlcRepository {

    private final ItemLlcJpaRepository jpaRepository;

    public ItemLlcRepositoryAdapter(ItemLlcJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public List<ItemLlc> saveAll(List<ItemLlc> entries) {
        return jpaRepository.saveAll(entries);
    }

    @Override
    public Optional<ItemLlc> findById(Long itemId) {
        return jpaRepository.findById(itemId);
    }

    @Override
    public List<ItemLlc> findAll() {
        return jpaRepository.findAll();
    }

    @Override
    public boolean existsDirty() {
        return jpaRepository.existsByDirtyTrue();
    }

    @Override
    public void markDirty(List<Long> itemIds) {
        if (itemIds != null && !itemIds.isEmpty()) {
            jpaRepository.markDirty(itemIds);
        }
    }

    /**
     * 전량 교체.
     *
     * <p>diff를 계산하지 않는다. LLC는 그래프 전체에서 결정되므로 어느 품목의 레벨이
     * 바뀌었는지 알려면 결국 전부 비교해야 하고, 그 비용이 재삽입보다 크다.
     */
    @Override
    public void replaceAll(List<ItemLlc> entries) {
        jpaRepository.deleteAllInBatch();
        jpaRepository.saveAll(entries);
    }

    @Override
    public Map<Long, Integer> findAllLevels() {
        Map<Long, Integer> levels = new LinkedHashMap<>();
        for (ItemLlc entry : jpaRepository.findAll()) {
            levels.put(entry.getItemId(), entry.getLowLevelCode());
        }
        return Map.copyOf(levels);
    }
}
