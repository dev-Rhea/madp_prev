package com.madp.domain.scm.application;

import com.madp.common.api.BomQueryPort;
import com.madp.common.api.dto.BomEdge;
import com.madp.common.event.BomChangedEvent;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.domain.scm.domain.entity.ItemLlc;
import com.madp.domain.scm.domain.repository.ItemLlcRepository;
import com.madp.domain.scm.domain.service.LlcCycleException;
import com.madp.domain.scm.domain.service.LlcResult;
import com.madp.domain.scm.domain.service.LowLevelCodeCalculator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Low-Level Code 영속화. <b>준비 기간의 {@link LowLevelCodeCalculator}가 여기서 DB에 연결된다.</b>
 *
 * <p><b>계산과 표시를 분리한다.</b> BOM이 바뀌면 {@code is_dirty}만 세우고, 실제 계산은
 * MRP 배치 시작 시 또는 강제 재계산 API로 한 번에 한다. BOM 등록 한 건마다 50만 간선을
 * 다시 훑으면 등록 API가 감당하지 못한다.
 *
 * <p><b>재계산은 항상 전량이다.</b> 부분 재계산이 불가능해서가 아니라, LLC가 그래프 전체에서
 * 결정되기 때문이다 — 간선 하나가 바뀌면 어느 품목의 레벨이든 흔들릴 수 있고, 영향 범위를
 * 정확히 좁히려면 결국 전체를 훑어야 한다.
 */
@Service
@Transactional(readOnly = true)
public class LlcRecalculationService {

    private static final Logger log = LoggerFactory.getLogger(LlcRecalculationService.class);

    private final BomQueryPort bomQueryPort;
    private final ItemLlcRepository itemLlcRepository;
    private final LowLevelCodeCalculator calculator;
    private final Clock clock;

    public LlcRecalculationService(@UpstreamData BomQueryPort bomQueryPort,
                                   ItemLlcRepository itemLlcRepository,
                                   LowLevelCodeCalculator calculator,
                                   Clock clock) {
        this.bomQueryPort = bomQueryPort;
        this.itemLlcRepository = itemLlcRepository;
        this.calculator = calculator;
        this.clock = clock;
    }

    /**
     * 전량 재계산 — {@code POST /api/v1/mrp/llc/recalculate}, MRP 배치 시작 시.
     *
     * @throws BusinessException 순환 BOM (ERR_SC_906 → ERR_SC_020으로 응답)
     */
    @Transactional
    public RecalculationResult recalculate() {
        Instant startedAt = Instant.now(clock);

        List<BomEdge> edges = bomQueryPort.findAllActiveEdges();
        List<Long> itemIds = bomQueryPort.findAllItemIdsInBom();

        LlcResult result = calculate(itemIds, edges);

        List<ItemLlc> entries = new ArrayList<>(result.itemCount());
        result.levelByItemId().forEach((itemId, level) ->
                entries.add(ItemLlc.calculated(itemId, level, startedAt)));

        itemLlcRepository.replaceAll(entries);

        log.info("LLC recalculated: items={}, edges={}, maxLevel={}",
                entries.size(), edges.size(), result.maxLevel());

        return new RecalculationResult(
                entries.size(), edges.size(), result.maxLevel(), startedAt);
    }

    /**
     * MRP 배치 시작 전 확인.
     *
     * <p>{@code madp.scm.mrp.llc.recalculate-on-start}가 true면 호출자가 바로
     * {@link #recalculate()}를 부르고, false면 이 검사가 ERR_SC_063으로 막는다.
     *
     * @throws BusinessException 재계산 필요 (ERR_SC_063)
     */
    public void requireClean() {
        if (needsRecalculation()) {
            throw new BusinessException(ErrorCode.ERR_SC_063)
                    .with("reason", "BOM changed since the last LLC calculation");
        }
    }

    /**
     * 재계산이 필요한가.
     *
     * <p><b>dirty 표시만 보면 안 된다.</b> dirty는 BOM API를 거친 변경만 남긴다. 한 번도
     * 계산한 적이 없는 DB, SQL로 BOM을 적재한 DB에는 LLC 행이 아예 없고, 따라서 dirty도
     * 없다. 그 상태로 MRP가 돌면 {@code MrpInput.levelOf()}가 모든 품목을 레벨 0으로 보고,
     * 엔진은 레벨 0의 처리 목록을 먼저 확정하므로 <b>완제품 아래가 통째로 전개되지 않는다.</b>
     *
     * <p>새 DB에 데모 시드를 넣고 MRP를 돌렸을 때 실제로 이렇게 됐다. 시드의
     * {@code UPDATE item_llc SET is_dirty = true}는 빈 테이블에서 0행을 바꿨고, 결과 저장이
     * Pegging 노드에 대응하는 줄이 없다며 멈췄다. 저장이 엄격하지 않았다면 FG-A 한 줄짜리
     * 결과가 조용히 남았을 것이다 — README가 LLC로 막는다고 적은 바로 그 증상이다.
     *
     * <p>그래서 BOM에 등장하는데 LLC가 없는 품목이 하나라도 있으면 낡은 것으로 본다.
     * 조회 둘이 늘지만 MRP는 어차피 같은 것을 곧 전부 읽는다.
     */
    public boolean needsRecalculation() {
        if (itemLlcRepository.existsDirty()) {
            return true;
        }
        Set<Long> calculated = itemLlcRepository.findAllLevels().keySet();
        return !calculated.containsAll(bomQueryPort.findAllItemIdsInBom());
    }

    /** 품목 ID → LLC. MRP가 레벨 순 처리 순서를 잡을 때 쓴다. */
    public Map<Long, Integer> currentLevels() {
        return itemLlcRepository.findAllLevels();
    }

    /**
     * BOM 변경 구독 — <b>계산하지 않고 표시만 한다.</b>
     *
     * <p>{@code AFTER_COMMIT}이어야 한다. BOM 저장이 롤백됐는데 dirty만 남으면,
     * 바뀐 것이 없는데도 다음 배치가 전량 재계산을 하게 된다.
     *
     * <p><b>{@code REQUIRES_NEW}여야 한다.</b> 커밋 이후라도 원래 트랜잭션의 자원은
     * 아직 묶여 있어서, 기본 전파({@code REQUIRED})는 이미 끝난 트랜잭션에 합류하고
     * 그 쓰기는 <b>영영 커밋되지 않는다.</b> dirty 표시가 조용히 사라지고 다음 MRP가
     * 낡은 LLC로 전개한다. Spring 6.1부터는 이 조합을 부팅 때 거부해서 앱이 뜨지 않았다.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(BomChangedEvent event) {
        markDirty(event);
    }

    /**
     * BOM 변경을 표시한다. 같은 프로세스에서는 {@link #on}이, master가 떨어져 있으면
     * Kafka 소비자가 부른다 (MSA ④). 호출자의 트랜잭션에 합류한다 — 소비자는 중복 방어와
     * 한 트랜잭션으로 묶는다.
     */
    @Transactional
    public void markDirty(BomChangedEvent event) {
        List<Long> affected = new ArrayList<>(event.affectedItemIds());
        affected.add(event.parentItemId());

        itemLlcRepository.markDirty(affected);
        log.debug("LLC marked dirty by BOM change: parent={}, affected={}",
                event.parentItemId(), affected.size());
    }

    /**
     * 순환 BOM은 계산 자체가 불가능하다.
     *
     * <p>도메인 예외(ERR_SC_906)는 배치 결과 기록용 코드다. 강제 재계산 API로 들어온
     * 요청에는 HTTP 응답이 필요하므로 ERR_SC_020(BOM 순환 참조, 422)으로 옮긴다.
     */
    private LlcResult calculate(List<Long> itemIds, List<BomEdge> edges) {
        try {
            return calculator.calculate(itemIds, edges);
        } catch (LlcCycleException e) {
            throw new BusinessException(ErrorCode.ERR_SC_020, e.getMessage())
                    .with("unresolvedItemIds", e.unresolvedItemIds())
                    .with("mrpExceptionCode", e.errorCode());
        }
    }

    /**
     * @param maxLevel 가장 깊은 레벨. 5레벨 BOM이면 4가 나와야 정상이다
     */
    public record RecalculationResult(
            int itemCount,
            int edgeCount,
            int maxLevel,
            Instant calculatedAt) {
    }
}
