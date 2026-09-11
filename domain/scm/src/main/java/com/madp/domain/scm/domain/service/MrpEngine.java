package com.madp.domain.scm.domain.service;

import com.madp.common.api.dto.BomComponent;
import com.madp.common.api.dto.ItemInfo;
import com.madp.domain.scm.domain.vo.MrpCalculation;
import com.madp.domain.scm.domain.vo.MrpDemand;
import com.madp.domain.scm.domain.vo.MrpExceptionCode;
import com.madp.domain.scm.domain.vo.MrpLine;
import com.madp.domain.scm.domain.vo.OrderType;
import com.madp.domain.scm.domain.vo.PeggingNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * MRP 전개 엔진. <b>이 프로젝트의 핵심이다.</b>
 *
 * <p>지금까지 만든 계산기들을 Low-Level Code 순서로 엮는다. DB도 Spring도 모른다 —
 * 입력을 전부 값으로 받으므로 인프라 없이 검증된다.
 *
 * <h2>왜 LLC 순서인가</h2>
 * 동일 자재가 여러 레벨에 등장할 때, 얕은 레벨에서 소요량을 확정해버리면 깊은 레벨에서
 * 발생할 소요를 놓친다. 볼트가 완제품 바로 아래(레벨 1)에도 들어가고 하위 조립품
 * 아래(레벨 3)에도 들어간다면, <b>레벨 3까지 기다렸다가 한 번에</b> 계산해야 한다.
 * LLC가 그 "기다릴 레벨"이고, 레벨 오름차순 처리가 그 규칙의 집행이다.
 *
 * <h2>전개 순서</h2>
 * <pre>
 *   레벨 0 : 확정 생산계획이 수요
 *   각 (품목, 소요일)마다
 *     총소요 → 순소요 → Lot Sizing → 계획 발주 수량 → 발주 착수일
 *     계획 발주 수량 &gt; 0 이면 하위로 전개
 *       하위 소요일 = <b>상위의 발주 착수일</b>   ← 생산 시작 시점에 자재가 있어야 한다
 *       하위 소요량 = 계획 발주 수량 × qtyPerUnit × (1 + scrapRate)
 * </pre>
 *
 * <p><b>순소요가 0이면 하위로 내려가지 않는다.</b> 재고로 충당되어 만들 필요가 없으니
 * 부품도 필요 없다. 이것이 MRP가 재고를 반영하는 방식이다.
 *
 * <h2>재고는 버킷을 따라 이월된다</h2>
 * 같은 품목의 버킷은 소요일 순으로 계산하고, 앞 버킷에서 쓰고 남은 재고 — 로트 반올림
 * 잉여 포함 — 를 다음 버킷이 넘겨받는다. 현재고와 입고예정은 한 번만 쓰이고, 안전재고는
 * 한 번만 확보된다.
 *
 * <p>예전에는 버킷마다 현재고를 새로 뺐다. 실제 데이터로 돌렸을 때 재고 300이 버킷 6개에서
 * 6번 쓰였다. 재고가 넉넉한 품목은 더 나쁘다 — 재고 10,000에 하루 1,000씩 30일이면
 * 매 버킷 순소요가 0이라 <b>20,000개가 모자라는데 발주가 한 건도 나오지 않는다.</b>
 * 테스트가 전부 소요일 하나짜리여서 드러나지 않았다.
 *
 * <p><b>하위 소요일은 상위의 소요일이 아니라 발주 착수일이다.</b> 완제품이 9/15에
 * 필요하고 리드타임이 3가동일이면 9/10에 생산을 시작하므로, 부품은 9/10에 있어야 한다.
 * 여기를 9/15로 잡으면 모든 하위 자재의 발주가 리드타임만큼 늦어진다.
 */
public final class MrpEngine {

    private final GrossRequirementCalculator grossCalculator;
    private final NetRequirementCalculator netCalculator;
    private final PlannedOrderQuantityCalculator orderQtyCalculator;
    private final LeadTimeOffsetter leadTimeOffsetter;
    private final MrpQuantityPolicy policy;

    public MrpEngine(GrossRequirementCalculator grossCalculator,
                     NetRequirementCalculator netCalculator,
                     PlannedOrderQuantityCalculator orderQtyCalculator,
                     LeadTimeOffsetter leadTimeOffsetter,
                     MrpQuantityPolicy policy) {
        this.grossCalculator = grossCalculator;
        this.netCalculator = netCalculator;
        this.orderQtyCalculator = orderQtyCalculator;
        this.leadTimeOffsetter = leadTimeOffsetter;
        this.policy = policy;
    }

    /**
     * @param input 계산에 필요한 모든 데이터. 조회는 호출자가 끝내고 값으로 넘긴다
     * @param today 발주일이 과거인지 판정하는 기준 (ERR_SC_901)
     */
    public MrpCalculation run(MrpInput input, LocalDate today) {
        Objects.requireNonNull(input, "input must not be null");

        PeggingRecorder pegging = new PeggingRecorder(policy);
        Map<MrpDemand.Key, MrpDemand> pending = new LinkedHashMap<>(input.topLevelDemands());
        List<MrpLine> lines = new ArrayList<>();
        // 품목별 직전 줄. 다음 버킷의 예상 가용재고와 입고 구간이 여기서 나온다
        Map<Long, MrpLine> previousByItem = new HashMap<>();

        recordDemandOrigins(input, pegging);

        int maxLevel = input.maxLevel();
        for (int level = 0; level <= maxLevel; level++) {
            List<MrpDemand.Key> atLevel = keysAtLevel(pending, input, level);

            for (MrpDemand.Key key : atLevel) {
                MrpDemand demand = pending.get(key);
                MrpLine line = calculateLine(key, demand, input, today, level,
                        previousByItem.get(key.itemId()));
                lines.add(line);
                previousByItem.put(key.itemId(), line);

                if (line.requiresOrder() && !line.isSkipped()) {
                    explode(line, input, pending, pegging);
                }
            }
        }
        return new MrpCalculation(lines, pegging.links(), maxLevel);
    }

    /**
     * 최상위 수요가 어느 생산계획에서 왔는지 먼저 기록한다.
     *
     * <p>이게 없으면 역추적이 최상위 품목에서 멈춘다. "볼트 12,000개를 왜 사는가"의 답은
     * "FG-A 때문"이 아니라 "9월 A차종 계획 P-1024 때문"이어야 조치가 가능하다.
     */
    private void recordDemandOrigins(MrpInput input, PeggingRecorder pegging) {
        input.topLevelDemands().keySet().forEach(key ->
                input.sourcesOf(key).forEach((planId, qty) -> pegging.record(
                        PeggingNode.demand(planId, key.requireDate()),
                        PeggingNode.item(key.itemId(), key.requireDate()),
                        qty)));
    }

    /**
     * 해당 레벨에서 처리할 키를 고른다.
     *
     * <p>정렬은 품목 ID → 소요일이다. 순서가 결정적이어야 같은 입력에서 같은 결과가 나오고,
     * 성능 Before/After 비교가 성립한다.
     */
    private List<MrpDemand.Key> keysAtLevel(Map<MrpDemand.Key, MrpDemand> pending,
                                            MrpInput input, int level) {
        return pending.keySet().stream()
                .filter(key -> input.levelOf(key.itemId()) == level)
                .sorted(Comparator.comparingLong(MrpDemand.Key::itemId)
                        .thenComparing(MrpDemand.Key::requireDate))
                .toList();
    }

    /**
     * 한 버킷을 계산한다.
     *
     * <p><b>재고를 이월한다.</b> 같은 품목의 버킷은 한 레벨 안에서 소요일 순으로 연달아
     * 처리된다 — {@link #keysAtLevel}이 품목 → 소요일로 정렬하고, LLC 덕분에 한 품목의 소요는
     * 그 레벨에 오기 전에 전부 모여 있다. 그래서 직전 버킷의 줄이 곧 이 버킷의 출발점이다.
     *
     * @param previous 같은 품목의 직전 버킷. 첫 버킷이면 null
     */
    private MrpLine calculateLine(MrpDemand.Key key, MrpDemand demand, MrpInput input,
                                  LocalDate today, int level, MrpLine previous) {

        ItemInfo item = input.item(key.itemId());
        List<MrpExceptionCode> exceptions = new ArrayList<>(2);

        BigDecimal onHand = input.onHand(key.itemId());
        BigDecimal projectedOnHand = previous == null ? onHand : previous.projectedOnHandAfter();
        BigDecimal scheduledReceipt = input.scheduledReceipt(key.itemId(),
                previous == null ? null : previous.requireDate(), key.requireDate());
        BigDecimal safetyStock = item == null ? BigDecimal.ZERO : orZero(item.safetyStock());

        BigDecimal net = netCalculator.netRequirement(
                key.itemId(), demand.scrapAdjusted(), projectedOnHand, scheduledReceipt,
                safetyStock);

        if (item == null) {
            // 품목 기준정보가 없으면 Lot Sizing도 리드타임도 알 수 없다
            exceptions.add(MrpExceptionCode.ERR_SC_904);
            return skippedLine(key, demand, onHand, projectedOnHand, scheduledReceipt, safetyStock,
                    net, level, null, null, exceptions);
        }

        BigDecimal plannedOrderQty = orderQtyCalculator.plannedOrderQty(net, input.supplyPolicy(item));
        if (safetyStock.signum() > 0 && onHand.compareTo(safetyStock) < 0) {
            exceptions.add(MrpExceptionCode.ERR_SC_902);
        }

        OrderType orderType = item.isManufactured() ? OrderType.WO : OrderType.PO;
        LeadTimeOffsetResult offset = leadTimeOffsetter.offsetBackward(
                key.requireDate(), item.leadTimeDays(), orderType, today);
        exceptions.addAll(offset.exceptions());

        return new MrpLine(
                key.itemId(), item.itemCode(), item.itemType(), level, key.requireDate(),
                demand.gross(), demand.scrapAdjusted(), onHand, projectedOnHand,
                scheduledReceipt, safetyStock,
                net, item.lotSizingPolicy(), item.lotSize(), plannedOrderQty,
                offset.orderReleaseDate(), orderType, item.leadTimeDays(),
                List.copyOf(exceptions));
    }

    /**
     * 하위 전개.
     *
     * <p>부품의 소요일은 상위의 <b>발주 착수일</b>이다. 상위 생산이 시작되는 시점에
     * 자재가 준비되어 있어야 한다.
     */
    private void explode(MrpLine line, MrpInput input,
                         Map<MrpDemand.Key, MrpDemand> pending, PeggingRecorder pegging) {

        LocalDate childRequireDate = line.orderReleaseDate();
        PeggingNode source = PeggingNode.item(line.itemId(), line.requireDate());

        for (BomComponent component : input.componentsOf(line.itemId())) {
            BigDecimal childGross = grossCalculator.componentRequirement(
                    line.plannedOrderQty(), component.qtyPerUnit(), null);
            BigDecimal childScrapAdjusted = grossCalculator.componentRequirement(
                    line.plannedOrderQty(), component.qtyPerUnit(), component.scrapRate());

            MrpDemand.Key childKey =
                    new MrpDemand.Key(component.childItemId(), childRequireDate);
            pending.merge(childKey,
                    new MrpDemand(childGross, childScrapAdjusted), MrpDemand::plus);

            pegging.record(source,
                    PeggingNode.item(component.childItemId(), childRequireDate),
                    childScrapAdjusted);
        }
    }

    private MrpLine skippedLine(MrpDemand.Key key, MrpDemand demand, BigDecimal onHand,
                                BigDecimal projectedOnHand,
                                BigDecimal scheduledReceipt, BigDecimal safetyStock,
                                BigDecimal net, int level, String itemCode, String itemType,
                                List<MrpExceptionCode> exceptions) {
        return new MrpLine(
                key.itemId(), itemCode, itemType, level, key.requireDate(),
                demand.gross(), demand.scrapAdjusted(), onHand, projectedOnHand,
                scheduledReceipt, safetyStock,
                net, null, null, BigDecimal.ZERO, null, null, null, List.copyOf(exceptions));
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
