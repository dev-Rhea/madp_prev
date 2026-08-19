package com.madp.domain.master.infrastructure.persistence;

import com.madp.domain.master.domain.entity.Item;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA 인터페이스. <b>infrastructure에 둔다</b> — 도메인은 Spring Data를 모른다.
 *
 * <p>메서드 이름에 {@code AndDeletedFalse}를 붙여 논리 삭제를 걸러낸다.
 */
public interface ItemJpaRepository extends JpaRepository<Item, Long> {

    Optional<Item> findByIdAndDeletedFalse(Long id);

    Optional<Item> findByItemCodeAndDeletedFalse(String itemCode);

    /** 논리 삭제된 것까지 본다. UNIQUE 제약이 삭제 여부를 가리지 않기 때문이다. */
    boolean existsByItemCode(String itemCode);

    List<Item> findAllByIdInAndDeletedFalse(List<Long> ids);
}
