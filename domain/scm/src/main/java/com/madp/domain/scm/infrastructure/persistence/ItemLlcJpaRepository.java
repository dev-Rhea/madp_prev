package com.madp.domain.scm.infrastructure.persistence;

import com.madp.domain.scm.domain.entity.ItemLlc;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;

public interface ItemLlcJpaRepository extends JpaRepository<ItemLlc, Long> {

    boolean existsByDirtyTrue();

    /**
     * 벌크 업데이트. 엔티티를 하나씩 로드해 플래그를 세우면 BOM 등록 한 건에
     * 수백 번의 select가 나간다.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update ItemLlc l set l.dirty = true where l.itemId in :itemIds")
    int markDirty(@Param("itemIds") Collection<Long> itemIds);
}
