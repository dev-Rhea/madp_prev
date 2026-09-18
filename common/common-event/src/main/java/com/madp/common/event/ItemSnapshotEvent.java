package com.madp.common.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * 품목 한 건의 <b>현재 상태 전체</b>. 생성·수정·삭제 어느 것이든 같은 모양으로 나간다.
 *
 * <p><b>변경분이 아니라 스냅샷이다.</b> "리드타임이 3에서 5로 바뀌었다"를 보내면 소비자는
 * 앞선 변경을 전부 받았다는 가정 위에서만 맞는 상태를 만든다. 하나라도 빠지거나 순서가
 * 뒤집히면 틀린 채로 굳는다. 전체를 보내면 가장 최신 것 하나만 반영해도 맞다 — 버전이
 * 그 "가장 최신"을 가린다.
 *
 * <p>삭제도 스냅샷이다({@code deleted = true}). 행을 지우라는 명령을 따로 두면 삭제와
 * 재생성의 순서가 뒤집혔을 때 되돌릴 방법이 없다.
 *
 * @param version        품목의 낙관적 락 값. <b>flush 뒤의 값이어야 한다</b> — 수정 이벤트가
 *                       수정 전 버전을 실으면 소비자가 낡은 이벤트로 보고 버린다
 * @param lotSizingPolicy {@code L4L} · {@code FOQ} · {@code POQ}. 이 모듈이 다른 모듈에
 *                       의존하지 않도록 문자열로 싣는다
 */
public record ItemSnapshotEvent(
        Long itemId,
        Long version,
        String itemCode,
        String name,
        String itemType,
        String unit,
        Long plantId,
        Integer leadTimeDays,
        String lotSizingPolicy,
        BigDecimal lotSize,
        Integer poqPeriods,
        BigDecimal moq,
        BigDecimal roundingValue,
        BigDecimal safetyStock,
        String setupGroup,
        boolean deleted,
        Instant occurredAt) implements DomainEvent {

    public static final String TYPE = "master.item.snapshot";

    public ItemSnapshotEvent {
        Objects.requireNonNull(itemId, "itemId must not be null");
        Objects.requireNonNull(version, "version must not be null");
        Objects.requireNonNull(itemCode, "itemCode must not be null");
        Objects.requireNonNull(itemType, "itemType must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }

    @Override
    public String eventType() {
        return TYPE;
    }

    @Override
    public String aggregateType() {
        return "item";
    }

    @Override
    public Long aggregateId() {
        return itemId;
    }

    @Override
    public Long aggregateVersion() {
        return version;
    }
}
