package com.madp.common.event;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;

/**
 * 공장 하나의 한 달치 가동 캘린더 <b>전체</b>.
 *
 * <p>하루 단위로 보내지 않는 이유 — 캘린더는 월 단위로 등록·정정되고, MRP가 읽는 것도
 * 구간이다. 한 달을 통째로 교체하면 "그 달에 없는 날은 미등록"이라는 뜻이 그대로 전해진다.
 * 하루씩 보내면 빠진 날이 미등록인지 아직 안 온 것인지 구분할 수 없다.
 *
 * <p>미등록일은 목록에 없다. 소비자도 채우지 않는다 — 평일을 가동일로 채우는 순간
 * 리드타임 역산이 조용히 틀린다 ({@code CalendarService.load}와 같은 규칙).
 *
 * <h2>애그리거트 ID</h2>
 * (공장, 연월)이 키인데 봉투의 {@code aggregateId}는 숫자 하나다. {@code plantId × 1,000,000
 * + yyyyMM}으로 접는다 — 공장 1의 2026년 9월은 {@code 1_202_609}. 연월이 여섯 자리를 넘지
 * 않으므로 겹치지 않는다.
 *
 * @param version 스냅샷 생성 시각(epoch 마이크로초). 캘린더에는 버전 컬럼이 없다
 */
public record CalendarSnapshotEvent(
        Long plantId,
        String yearMonth,
        Long version,
        List<Day> days,
        Instant occurredAt) implements DomainEvent {

    public static final String TYPE = "master.calendar.snapshot";

    /** 등록된 하루. */
    public record Day(LocalDate date, boolean workingDay) {

        public Day {
            Objects.requireNonNull(date, "date must not be null");
        }
    }

    public CalendarSnapshotEvent {
        Objects.requireNonNull(plantId, "plantId must not be null");
        Objects.requireNonNull(yearMonth, "yearMonth must not be null");
        Objects.requireNonNull(version, "version must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        YearMonth.parse(yearMonth);
        days = List.copyOf(Objects.requireNonNull(days, "days must not be null"));
    }

    public static CalendarSnapshotEvent of(long plantId, YearMonth month, List<Day> days,
                                           Instant snapshotAt) {
        long micros = snapshotAt.getEpochSecond() * 1_000_000L + snapshotAt.getNano() / 1_000;
        return new CalendarSnapshotEvent(plantId, month.toString(), micros, days, snapshotAt);
    }

    /** (공장, 연월) → 봉투의 애그리거트 ID. */
    public static long aggregateIdOf(long plantId, YearMonth month) {
        return plantId * 1_000_000L + month.getYear() * 100L + month.getMonthValue();
    }

    @Override
    public String eventType() {
        return TYPE;
    }

    @Override
    public String aggregateType() {
        return "calendar_month";
    }

    @Override
    public Long aggregateId() {
        return aggregateIdOf(plantId, YearMonth.parse(yearMonth));
    }

    @Override
    public Long aggregateVersion() {
        return version;
    }
}
