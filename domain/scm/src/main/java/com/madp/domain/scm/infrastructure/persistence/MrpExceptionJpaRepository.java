package com.madp.domain.scm.infrastructure.persistence;

import com.madp.domain.scm.domain.entity.MrpException;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MrpExceptionJpaRepository extends JpaRepository<MrpException, Long> {
}
