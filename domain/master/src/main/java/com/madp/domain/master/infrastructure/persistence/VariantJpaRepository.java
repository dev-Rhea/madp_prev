package com.madp.domain.master.infrastructure.persistence;

import com.madp.domain.master.domain.entity.Variant;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * Variant Spring Data 인터페이스. 도메인은 이 타입을 모른다 —
 * {@code MasterRepositories.Variants}만 본다. {@link MasterRepositoryAdapters}가 잇는다.
 */
public interface VariantJpaRepository extends JpaRepository<Variant, Long> {
    boolean existsByVariantCode(String variantCode);

    List<Variant> findAllByOrderByIdAsc();

    List<Variant> findAllByItemIdOrderByIdAsc(Long itemId);

    List<Variant> findAllByNameContainingIgnoreCaseOrderByIdAsc(String keyword);

    List<Variant> findAllByItemIdAndNameContainingIgnoreCaseOrderByIdAsc(
            Long itemId, String keyword);
}
