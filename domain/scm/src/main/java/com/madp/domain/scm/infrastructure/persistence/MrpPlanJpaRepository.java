package com.madp.domain.scm.infrastructure.persistence;

import com.madp.domain.scm.domain.entity.MrpPlan;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface MrpPlanJpaRepository extends JpaRepository<MrpPlan, Long> {

    /**
     * 컬럼 하나만 바꾼다 — {@code MrpPlanRepository.linkJobExecution} 참고.
     *
     * <p>{@code @Transactional}을 여기 둔다. 부르는 쪽({@code MrpJobLauncher})은
     * Spring Batch가 기존 트랜잭션 안의 Job 생성을 거부하므로 트랜잭션 없이 돈다.
     */
    @Transactional
    @Modifying
    @Query("update MrpPlan p set p.jobExecutionId = :jobExecutionId where p.id = :mrpPlanId")
    int linkJobExecution(@Param("mrpPlanId") Long mrpPlanId,
                         @Param("jobExecutionId") Long jobExecutionId);
}
