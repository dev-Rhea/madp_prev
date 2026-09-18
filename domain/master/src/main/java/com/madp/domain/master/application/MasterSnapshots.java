package com.madp.domain.master.application;

import com.madp.common.event.BomSnapshotEvent;
import com.madp.common.event.CalendarSnapshotEvent;
import com.madp.common.event.ItemSnapshotEvent;
import com.madp.common.event.LineSnapshotEvent;
import com.madp.domain.master.domain.entity.Item;
import com.madp.domain.master.domain.entity.Line;

import java.time.Instant;
import java.time.YearMonth;
import java.util.List;

/** 엔티티 → 스냅샷 이벤트. 생성·수정·삭제·재동기화가 같은 변환을 쓴다. */
final class MasterSnapshots {

    private MasterSnapshots() {
    }

    /**
     * @param item flush가 끝난 엔티티. 버전이 이 호출 시점의 값으로 실린다
     */
    static ItemSnapshotEvent item(Item item, Instant occurredAt) {
        return new ItemSnapshotEvent(
                item.getId(),
                item.getVersion(),
                item.getItemCode(),
                item.getName(),
                item.getItemType().name(),
                item.getUnit(),
                item.getPlantId(),
                item.getLeadTimeDays(),
                item.getLotSizingPolicy() == null ? null : item.getLotSizingPolicy().name(),
                item.getLotSize(),
                item.getPoqPeriods(),
                item.getMoq(),
                item.getRoundingValue(),
                item.getSafetyStock(),
                item.getSetupGroup(),
                item.isDeleted(),
                occurredAt);
    }

    static BomSnapshotEvent bom(Long parentItemId, List<BomSnapshotEvent.Component> components,
                                Instant snapshotAt) {
        return BomSnapshotEvent.of(parentItemId, components, snapshotAt);
    }

    static LineSnapshotEvent line(Line line, Instant snapshotAt) {
        return LineSnapshotEvent.of(line.getId(), line.getPlantId(), line.getLineCode(),
                line.getName(), line.getDailyCapacity(), line.getSetupGroup(), line.isActive(),
                snapshotAt);
    }

    static CalendarSnapshotEvent calendar(long plantId, YearMonth month,
                                          List<CalendarSnapshotEvent.Day> days,
                                          Instant snapshotAt) {
        return CalendarSnapshotEvent.of(plantId, month, days, snapshotAt);
    }
}
