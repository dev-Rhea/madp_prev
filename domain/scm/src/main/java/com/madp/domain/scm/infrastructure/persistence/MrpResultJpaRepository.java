package com.madp.domain.scm.infrastructure.persistence;

import com.madp.domain.scm.domain.entity.MrpResult;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MrpResultJpaRepository extends JpaRepository<MrpResult, Long> {
}
