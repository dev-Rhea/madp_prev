package com.madp.domain.scm.infrastructure.persistence;

import com.madp.domain.scm.domain.entity.MrpPlan;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MrpPlanJpaRepository extends JpaRepository<MrpPlan, Long> {
}
