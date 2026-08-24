package com.madp.domain.scm.infrastructure.persistence;

import com.madp.domain.scm.domain.entity.MrpPegging;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MrpPeggingJpaRepository extends JpaRepository<MrpPegging, Long> {
}
