package com.madp.domain.scm.infrastructure.persistence;

import com.madp.domain.scm.domain.entity.ItemLlc;
import com.madp.domain.scm.domain.repository.ItemLlcRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class ItemLlcRepositoryAdapter implements ItemLlcRepository {

    private final ItemLlcJpaRepository jpaRepository;
    private final EntityManager entityManager;

    public ItemLlcRepositoryAdapter(ItemLlcJpaRepository jpaRepository,
                                    EntityManager entityManager) {
        this.jpaRepository = jpaRepository;
        this.entityManager = entityManager;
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
     *
     * <p><b>{@code saveAll}이 아니라 {@code persist}다.</b> {@code item_id}를 직접 정하는
     * 엔티티라 Spring Data는 새 행인지 알 수 없고, {@code save}가 {@code merge}로 가서
     * <b>행마다 SELECT를 먼저 날린다.</b> 방금 전부 지운 테이블이니 찾을 것도 없다.
     * 10k 품목 DB에서 재계산 한 번에 SELECT 9,999번이 실제로 나갔다. insert는
     * {@code hibernate.jdbc.batch_size}로 묶인다.
     *
     * <p>같은 ID의 엔티티가 영속성 컨텍스트에 있으면 {@code persist}가 실패한다. 그래서
     * 이 저장소의 조회는 엔티티를 싣지 않는다 — {@link #findAllLevels()} 참고.
     */
    @Override
    public void replaceAll(List<ItemLlc> entries) {
        jpaRepository.deleteAllInBatch();
        entries.forEach(entityManager::persist);
    }

    /**
     * <b>엔티티가 아니라 두 컬럼만 읽는다.</b> MRP가 시작할 때마다 같은 트랜잭션에서
     * 이것을 부른 뒤 {@link #replaceAll}이 이어질 수 있다. 엔티티로 읽으면 10만 개가
     * 영속성 컨텍스트에 남아 이어지는 {@code persist}와 ID가 부딪힐 수 있다.
     */
    @Override
    public Map<Long, Integer> findAllLevels() {
        Map<Long, Integer> levels = new LinkedHashMap<>();
        for (Object[] row : jpaRepository.findAllItemLevels()) {
            levels.put((Long) row[0], (Integer) row[1]);
        }
        return Map.copyOf(levels);
    }
}
