package com.madp.domain.master.infrastructure.persistence;

import com.madp.domain.master.domain.entity.Item;
import com.madp.domain.master.domain.repository.ItemRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 도메인 저장소 인터페이스를 Spring Data 구현에 연결한다.
 *
 * <p>얇은 어댑터지만 이 한 겹이 도메인과 Spring Data를 분리한다.
 */
@Repository
public class ItemRepositoryAdapter implements ItemRepository {

    private final ItemJpaRepository jpaRepository;

    public ItemRepositoryAdapter(ItemJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public Item save(Item item) {
        return jpaRepository.save(item);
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
        return ids.isEmpty() ? List.of() : jpaRepository.findAllByIdInAndDeletedFalse(ids);
    }
}
