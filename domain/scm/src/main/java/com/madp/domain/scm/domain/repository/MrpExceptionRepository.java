package com.madp.domain.scm.domain.repository;

import com.madp.domain.scm.domain.entity.MrpException;

import java.util.List;

/**
 * MRP 예외 저장소.
 */
public interface MrpExceptionRepository {

    List<MrpException> saveAll(List<MrpException> exceptions);

    List<MrpException> findByPlanId(Long mrpPlanId);

    int deleteByPlanId(Long mrpPlanId);
}
