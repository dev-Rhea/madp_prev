package com.madp.common.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 상위 품목 하나의 <b>활성 구성품 전체</b>.
 *
 * <p>소비자는 {@code parentItemId}의 행을 지우고 이 목록으로 통째로 다시 넣는다. 무엇이
 * 추가·삭제됐는지 계산하지 않는다 — diff를 맞추려는 순간 이벤트가 빠짐없이 순서대로
 * 왔다는 가정에 기대게 된다. 구성품이 하나도 없으면 빈 목록이고, 그 상위의 행이 전부
 * 지워진다.
 *
 * <p>{@link BomChangedEvent}와 따로 둔다. 그쪽은 "LLC가 낡았다"는 신호라 영향받는 품목
 * ID만 싣고, 같은 프로세스의 리스너가 쓴다. 이쪽은 Read-Model을 채우는 상태다.
 *
 * <h2>버전</h2>
 * BOM에는 상위 품목 단위의 버전 컬럼이 없다. 그래서 스냅샷을 만든 시각을 마이크로초로
 * 싣는다. 같은 상위의 스냅샷 둘이 뒤집혀 오면 늦게 만든 쪽이 이긴다.
 *
 * <p><b>한계가 있다.</b> 같은 상위를 동시에 바꾸는 두 트랜잭션은 시각 순서와 커밋 순서가
 * 다를 수 있다. BOM 등록은 상위 단위로 드물게 일어나는 작업이라 받아들였고, 어긋나도
 * 재동기화가 현재 상태로 덮는다.
 *
 * @param version 스냅샷 생성 시각(epoch 마이크로초)
 */
public record BomSnapshotEvent(
        Long parentItemId,
        Long version,
        List<Component> components,
        Instant occurredAt) implements DomainEvent {

    public static final String TYPE = "master.bom.snapshot";

    /** 구성품 한 줄. {@code seq}는 MRP 입력의 정렬 순서를 master와 같게 맞추는 데 쓴다. */
    public record Component(
            Long childItemId,
            BigDecimal qtyPerUnit,
            BigDecimal scrapRate,
            int seq) {

        public Component {
            Objects.requireNonNull(childItemId, "childItemId must not be null");
            Objects.requireNonNull(qtyPerUnit, "qtyPerUnit must not be null");
        }
    }

    public BomSnapshotEvent {
        Objects.requireNonNull(parentItemId, "parentItemId must not be null");
        Objects.requireNonNull(version, "version must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        components = List.copyOf(Objects.requireNonNull(components, "components must not be null"));
    }

    /** 스냅샷 시각을 버전으로 쓴다. */
    public static BomSnapshotEvent of(Long parentItemId, List<Component> components,
                                      Instant snapshotAt) {
        long micros = snapshotAt.getEpochSecond() * 1_000_000L + snapshotAt.getNano() / 1_000;
        return new BomSnapshotEvent(parentItemId, micros, components, snapshotAt);
    }

    @Override
    public String eventType() {
        return TYPE;
    }

    /** 품목과 다른 애그리거트다 — 품목 버전과 BOM 버전은 서로 비교할 수 없다. */
    @Override
    public String aggregateType() {
        return "bom";
    }

    @Override
    public Long aggregateId() {
        return parentItemId;
    }

    @Override
    public Long aggregateVersion() {
        return version;
    }
}
