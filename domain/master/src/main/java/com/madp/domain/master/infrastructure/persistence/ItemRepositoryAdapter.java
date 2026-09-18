package com.madp.domain.master.infrastructure.persistence;

import com.madp.domain.master.domain.entity.Item;
import com.madp.domain.master.domain.repository.ItemRepository;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 도메인 저장소 인터페이스를 Spring Data 구현에 연결한다.
 *
 * <p>얇은 어댑터지만 이 한 겹이 도메인과 Spring Data를 분리한다.
 */
@Repository
public class ItemRepositoryAdapter implements ItemRepository {

    /**
     * {@code IN} 한 번에 넣는 ID 수.
     *
     * <p>PostgreSQL JDBC는 문장 하나에 바인드 파라미터를 <b>65,535개</b>까지만 받는다. MRP는
     * BOM에 등장하는 품목 전부를 여기로 읽으므로, 품목 10만 규모에서 한 번에 넘기면
     * 계산에 들어가기도 전에 실패한다 — 실제로 99,883개를 넘겨 그렇게 됐다. 소규모 시드로만
     * 돌려서 드러나지 않았다.
     */
    static final int IN_CHUNK = 10_000;

    private final ItemJpaRepository jpaRepository;

    public ItemRepositoryAdapter(ItemJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public Item save(Item item) {
        return jpaRepository.save(item);
    }

    @Override
    public Item saveAndFlush(Item item) {
        return jpaRepository.saveAndFlush(item);
    }

    @Override
    public Optional<Item> findById(Long id) {
        return jpaRepository.findByIdAndDeletedFalse(id);
    }

    @Override
    public Optional<Item> findByItemCode(String itemCode) {
        return jpaRepository.findByItemCodeAndDeletedFalse(itemCode);
    }

    @Override
    public boolean existsByItemCode(String itemCode) {
        return jpaRepository.existsByItemCode(itemCode);
    }

    @Override
    public List<Item> findAllByIdIn(List<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        List<Item> found = new ArrayList<>(ids.size());
        for (int from = 0; from < ids.size(); from += IN_CHUNK) {
            List<Long> chunk = ids.subList(from, Math.min(from + IN_CHUNK, ids.size()));
            found.addAll(jpaRepository.findAllByIdInAndDeletedFalse(chunk));
        }
        return found;
    }
}
