package com.madp.domain.demand.infrastructure.persistence;

import com.madp.domain.demand.domain.entity.DemandPlan;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.YearMonth;

public interface DemandPlanJpaRepository extends JpaRepository<DemandPlan, Long> {

    /**
     * variantId가 null일 수 있어 메서드 이름 규칙으로는 표현이 안 된다.
     * {@code = null}은 SQL에서 항상 false이므로 명시적으로 is null 분기를 쓴다.
     */
    @Query("""
            select count(d) > 0 from DemandPlan d
            where d.salesChannelId = :salesChannelId
              and d.itemId = :itemId
              and d.yearMonth = :yearMonth
              and ((:variantId is null and d.variantId is null) or d.variantId = :variantId)
            """)
    boolean existsByUniqueKey(@Param("salesChannelId") Long salesChannelId,
                              @Param("itemId") Long itemId,
                              @Param("variantId") Long variantId,
                              @Param("yearMonth") YearMonth yearMonth);
}
