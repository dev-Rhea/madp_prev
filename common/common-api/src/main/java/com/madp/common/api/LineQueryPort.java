package com.madp.common.api;

import com.madp.common.api.dto.LineInfo;

import java.util.List;
import java.util.Optional;

/**
 * 라인 조회 Port. production이 CAPA를 판정하려면 라인 정보가 필요하다.
 */
public interface LineQueryPort {

    Optional<LineInfo> findById(long lineId);

    /** 활성 라인만. */
    List<LineInfo> findActiveByPlant(long plantId);
}
