package com.madp.domain.scm.domain.repository;

import com.madp.domain.scm.domain.entity.ItemLlc;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Low-Level Code 저장소.
 */
public interface ItemLlcRepository {

    List<ItemLlc> saveAll(List<ItemLlc> entries);

    Optional<ItemLlc> findById(Long itemId);

    List<ItemLlc> findAll();

    /**
     * 재계산이 필요한 상태인지. MRP 배치 시작 시 확인한다 (ERR_SC_063).
     *
     * <p>개수를 세지 않고 존재만 본다 — 한 건이라도 dirty면 어차피 전량 재계산이다.
     */
    boolean existsDirty();

    /** 지정 품목을 dirty로 표시. 없는 품목은 무시한다. */
    void markDirty(List<Long> itemIds);

    /** 전량 교체. 재계산은 항상 전체를 다시 쓴다. */
    void replaceAll(List<ItemLlc> entries);

    /** 품목 ID → LLC. MRP가 레벨 순 처리 순서를 잡을 때 쓴다. */
    Map<Long, Integer> findAllLevels();
}
