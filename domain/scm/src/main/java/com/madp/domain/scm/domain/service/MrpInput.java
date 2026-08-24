package com.madp.domain.scm.domain.service;

import com.madp.common.api.dto.BomComponent;
import com.madp.common.api.dto.ItemInfo;
import com.madp.domain.scm.domain.vo.ItemSupplyPolicy;
import com.madp.domain.scm.domain.vo.MrpDemand;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * MRP 계산에 필요한 데이터 전체. <b>조회는 끝난 상태로 넘어온다.</b>
 *
 * <p>엔진이 계산 도중 저장소를 부르면 품목 수 × 소요일 수만큼 쿼리가 나간다. 10만 품목이면
 * 그것만으로 배치가 끝나지 않는다. 필요한 것을 미리 모아 넘기면 엔진은 순수 계산이 되고,
 * 인프라 없이 테스트할 수 있게 된다.
 *
 * <p>입고예정은 <b>소요일 이전 도착분만</b> 합산되어 들어온다. 소요일 당일 도착은 늦다 —
 * {@code require_date}는 그날 시작 시점에 자재가 있어야 한다는 뜻이다.
 */
public final class MrpInput {

    private final Map<MrpDemand.Key, MrpDemand> topLevelDemands;
    private final Map<Long, ItemInfo> items;
    private final Map<Long, List<BomComponent>> componentsByParent;
    private final Map<Long, BigDecimal> onHandByItem;
    private final Map<Long, List<DatedQty>> receiptsByItem;
    private final Map<Long, Integer> levelByItem;
    private final int maxLevel;

    private MrpInput(Map<MrpDemand.Key, MrpDemand> topLevelDemands,
                     Map<Long, ItemInfo> items,
                     Map<Long, List<BomComponent>> componentsByParent,
                     Map<Long, BigDecimal> onHandByItem,
                     Map<Long, List<DatedQty>> receiptsByItem,
                     Map<Long, Integer> levelByItem) {
        this.topLevelDemands = topLevelDemands;
        this.items = items;
        this.componentsByParent = componentsByParent;
        this.onHandByItem = onHandByItem;
        this.receiptsByItem = receiptsByItem;
        this.levelByItem = levelByItem;
        this.maxLevel = levelByItem.values().stream().mapToInt(Integer::intValue).max().orElse(0);
    }

    public static Builder builder() {
        return new Builder();
    }

    Map<MrpDemand.Key, MrpDemand> topLevelDemands() {
        return topLevelDemands;
    }

    int maxLevel() {
        return maxLevel;
    }

    /**
     * 품목의 Low-Level Code.
     *
     * <p>LLC가 없는 품목은 0으로 본다 — BOM에 등장하지 않는 품목이므로 최상위와 같다.
     */
    int levelOf(long itemId) {
        return levelByItem.getOrDefault(itemId, 0);
    }

    /** 기준정보가 없으면 null. 호출자가 ERR_SC_904로 처리한다. */
    ItemInfo item(long itemId) {
        return items.get(itemId);
    }

    List<BomComponent> componentsOf(long itemId) {
        return componentsByParent.getOrDefault(itemId, List.of());
    }

    BigDecimal onHand(long itemId) {
        return onHandByItem.getOrDefault(itemId, BigDecimal.ZERO);
    }

    /** 소요일 <b>이전</b>에 도착하는 입고예정 합계. 당일 도착은 늦으므로 제외된다. */
    BigDecimal scheduledReceipt(long itemId, LocalDate requireDate) {
        BigDecimal total = BigDecimal.ZERO;
        for (DatedQty receipt : receiptsByItem.getOrDefault(itemId, List.of())) {
            if (receipt.date().isBefore(requireDate)) {
                total = total.add(receipt.qty());
            }
        }
        return total;
    }

    /** MRP 계산에 필요한 품목 발주 속성만 추린다. */
    ItemSupplyPolicy supplyPolicy(ItemInfo item) {
        return new ItemSupplyPolicy(
                item.itemId(), item.lotSizingPolicy(), item.lotSize(),
                item.moq(), item.roundingValue(), item.unit());
    }

    /** 입고예정 한 건. */
    public record DatedQty(LocalDate date, BigDecimal qty) {
    }

    public static final class Builder {

        private final Map<MrpDemand.Key, MrpDemand> demands = new LinkedHashMap<>();
        private final Map<Long, List<BomComponent>> components = new HashMap<>();
        private final Map<Long, BigDecimal> onHand = new HashMap<>();
        private final Map<Long, List<DatedQty>> receipts = new HashMap<>();
        private Map<Long, ItemInfo> items = Map.of();
        private Map<Long, Integer> levels = Map.of();

        /**
         * 최상위 수요를 더한다. 같은 품목·날짜가 여러 생산계획에서 오면 합산된다.
         *
         * <p>스크랩은 붙이지 않는다 — 최상위는 만들 대상 자체이지 누군가의 구성품이 아니다.
         */
        public Builder addTopLevelDemand(long itemId, LocalDate requireDate, BigDecimal qty) {
            demands.merge(new MrpDemand.Key(itemId, requireDate),
                    MrpDemand.of(qty), MrpDemand::plus);
            return this;
        }

        public Builder items(List<ItemInfo> itemInfos) {
            this.items = itemInfos.stream()
                    .collect(Collectors.toMap(ItemInfo::itemId, Function.identity(),
                            (first, second) -> first));
            return this;
        }

        public Builder components(List<BomComponent> bomComponents) {
            for (BomComponent component : bomComponents) {
                components.computeIfAbsent(component.parentItemId(), k -> new ArrayList<>())
                        .add(component);
            }
            return this;
        }

        public Builder onHand(long itemId, BigDecimal quantity) {
            onHand.merge(itemId, quantity, BigDecimal::add);
            return this;
        }

        public Builder scheduledReceipt(long itemId, LocalDate expectedDate, BigDecimal qty) {
            receipts.computeIfAbsent(itemId, k -> new ArrayList<>())
                    .add(new DatedQty(expectedDate, qty));
            return this;
        }

        /** 품목 ID → Low-Level Code. {@code item_llc} 테이블에서 온다. */
        public Builder levels(Map<Long, Integer> levelByItem) {
            this.levels = Map.copyOf(levelByItem);
            return this;
        }

        public MrpInput build() {
            return new MrpInput(Map.copyOf(demands), items, Map.copyOf(components),
                    Map.copyOf(onHand), Map.copyOf(receipts), levels);
        }
    }
}
