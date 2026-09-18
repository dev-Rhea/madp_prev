package com.madp.common.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * 생산 라인 한 건의 현재 상태. production Read-Model이 CAPA 검증에 쓴다.
 *
 * <p>라인에는 버전 컬럼이 없어 {@link BomSnapshotEvent}처럼 스냅샷 생성 시각(epoch
 * 마이크로초)을 버전으로 싣는다.
 *
 * @param version 스냅샷 생성 시각(epoch 마이크로초)
 */
public record LineSnapshotEvent(
        Long lineId,
        Long version,
        Long plantId,
        String lineCode,
        String name,
        BigDecimal dailyCapacity,
        String setupGroup,
        boolean active,
        Instant occurredAt) implements DomainEvent {

    public static final String TYPE = "master.line.snapshot";

    public LineSnapshotEvent {
        Objects.requireNonNull(lineId, "lineId must not be null");
        Objects.requireNonNull(version, "version must not be null");
        Objects.requireNonNull(lineCode, "lineCode must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }

    public static LineSnapshotEvent of(Long lineId, Long plantId, String lineCode, String name,
                                       BigDecimal dailyCapacity, String setupGroup,
                                       boolean active, Instant snapshotAt) {
        long micros = snapshotAt.getEpochSecond() * 1_000_000L + snapshotAt.getNano() / 1_000;
        return new LineSnapshotEvent(lineId, micros, plantId, lineCode, name, dailyCapacity,
                setupGroup, active, snapshotAt);
    }

    @Override
    public String eventType() {
        return TYPE;
    }

    @Override
    public String aggregateType() {
        return "line";
    }

    @Override
    public Long aggregateId() {
        return lineId;
    }

    @Override
    public Long aggregateVersion() {
        return version;
    }
}
