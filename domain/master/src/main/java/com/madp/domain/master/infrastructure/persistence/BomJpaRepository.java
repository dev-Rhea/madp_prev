package com.madp.domain.master.infrastructure.persistence;

import com.madp.domain.master.domain.entity.Bom;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface BomJpaRepository extends JpaRepository<Bom, Long> {

    @Query("select b.childItemId from Bom b where b.parentItemId = :parentItemId and b.active = true")
    List<Long> findChildItemIds(@Param("parentItemId") long parentItemId);

    @Query("select b.parentItemId from Bom b where b.childItemId = :childItemId and b.active = true")
    List<Long> findParentItemIds(@Param("childItemId") long childItemId);

    boolean existsByChildItemIdAndActiveTrue(long childItemId);

    boolean existsByParentItemIdAndChildItemIdAndActiveTrue(long parentItemId, long childItemId);
}
