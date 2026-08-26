package com.madp.domain.scm.application;

import com.madp.domain.scm.domain.entity.MrpException;
import com.madp.domain.scm.domain.entity.MrpPegging;
import com.madp.domain.scm.domain.entity.MrpResult;
import com.madp.domain.scm.domain.repository.MrpExceptionRepository;
import com.madp.domain.scm.domain.repository.MrpPeggingRepository;
import com.madp.domain.scm.domain.repository.MrpResultRepository;
import com.madp.domain.scm.domain.service.MrpQuantityPolicy;
import com.madp.domain.scm.domain.vo.MrpCalculation;
import com.madp.domain.scm.domain.vo.MrpExceptionCode;
import com.madp.domain.scm.domain.vo.MrpLine;
import com.madp.domain.scm.domain.vo.PeggingLink;
import com.madp.domain.scm.domain.vo.PeggingNode;
import com.madp.domain.scm.domain.vo.RiskLevel;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 계산 결과를 {@code mrp_result} · {@code mrp_pegging} · {@code mrp_exception}에 쓴다.
 *
 * <p><b>순서가 강제되어 있다.</b> Pegging은 {@code mrp_result_id}를 가리키는데, 계산 중의
 * Pegging 노드는 {@code (품목, 소요일)}로만 식별된다. 결과 행을 먼저 저장해 PK를 받은 뒤에야
 * 노드를 행에 붙일 수 있다.
 *
 * <pre>
 *   1. mrp_result 저장        → (품목, 소요일) → mrp_result_id 확보
 *   2. mrp_pegging 저장       → 노드를 결과 행 PK로 치환
 *   3. mrp_exception 저장
 * </pre>
 *
 * <p><b>위험도는 여기서 굳는다.</b> 조회 시점에 오늘 날짜로 다시 계산하면 같은 회차의
 * 결과가 날마다 달라져 회차 비교가 성립하지 않는다.
 */
@Component
public class MrpResultWriter {

    /** MEDIUM 판정 기준. ERD의 "오늘 + 7일". */
    private static final int MEDIUM_THRESHOLD_DAYS = 7;

    /** 경로 원소 구분자. 조회 측이 같은 값으로 나눈다. */
    public static final String PATH_SEPARATOR = ">";

    /** 경로 문자열 추적 상한. 손상된 데이터에서 무한히 올라가지 않게 한다. */
    private static final int MAX_PATH_DEPTH = 64;

    private final MrpResultRepository resultRepository;
    private final MrpPeggingRepository peggingRepository;
    private final MrpExceptionRepository exceptionRepository;
    private final MrpQuantityPolicy policy;

    public MrpResultWriter(MrpResultRepository resultRepository,
                           MrpPeggingRepository peggingRepository,
                           MrpExceptionRepository exceptionRepository,
                           MrpQuantityPolicy policy) {
        this.resultRepository = resultRepository;
        this.peggingRepository = peggingRepository;
        this.exceptionRepository = exceptionRepository;
        this.policy = policy;
    }

    /**
     * 한 회차의 계산 결과 전체를 저장한다.
     *
     * @param today 위험도 판정 기준일. 저장 시점에 굳는다
     * @return 저장 요약. 배치 로그와 완료 처리에 쓴다
     */
    public WriteSummary write(Long mrpPlanId, MrpCalculation calculation, LocalDate today) {
        List<MrpResult> results = saveResults(mrpPlanId, calculation, today);
        Map<MrpResult.Key, Long> resultIds = indexById(results);

        int peggingCount = savePegging(calculation, resultIds);
        int exceptionCount = saveExceptions(mrpPlanId, calculation);

        return new WriteSummary(results.size(), peggingCount, exceptionCount);
    }

    /**
     * 회차의 기존 결과를 전부 지운다. <b>재실행 전에 호출한다.</b>
     *
     * <p>순서가 저장의 역순이다 — Pegging이 결과 행을 가리키므로 자식부터 지운다.
     * 물리 FK는 없지만 순서를 뒤집으면 중간에 끊겼을 때 고아 행이 남는다.
     *
     * @return 지운 행 수 합계. 0이면 첫 실행이라는 뜻이다
     */
    public int purge(Long mrpPlanId) {
        int pegging = peggingRepository.deleteByPlanId(mrpPlanId);
        int exceptions = exceptionRepository.deleteByPlanId(mrpPlanId);
        int results = resultRepository.deleteByPlanId(mrpPlanId);
        return pegging + exceptions + results;
    }

    private List<MrpResult> saveResults(Long mrpPlanId, MrpCalculation calculation,
                                        LocalDate today) {
        List<MrpResult> rows = new ArrayList<>(calculation.lines().size());
        for (MrpLine line : calculation.lines()) {
            RiskLevel risk = line.riskLevel(today, MEDIUM_THRESHOLD_DAYS);
            rows.add(MrpResult.of(mrpPlanId, line, risk, policy.storageScale()));
        }
        return resultRepository.saveAll(rows);
    }

    private Map<MrpResult.Key, Long> indexById(List<MrpResult> results) {
        Map<MrpResult.Key, Long> index = new HashMap<>(results.size());
        for (MrpResult result : results) {
            if (result.getId() == null) {
                throw new IllegalStateException(
                        "mrp_result was not assigned an id — pegging cannot reference it: "
                                + result.key());
            }
            index.put(result.key(), result.getId());
        }
        return index;
    }

    /**
     * Pegging 저장. 노드를 결과 행 PK로 치환한다.
     *
     * <p>결과 행이 없는 노드를 만나면 <b>멈춘다.</b> 전개된 소요에는 반드시 대응하는 결과
     * 행이 있어야 하고, 없다는 것은 엔진이 줄을 빠뜨렸다는 뜻이다. 조용히 건너뛰면 근거가
     * 비어 있는 발주가 남는다.
     */
    private int savePegging(MrpCalculation calculation, Map<MrpResult.Key, Long> resultIds) {
        Map<PeggingNode, List<PeggingLink>> upstream = indexByComponent(calculation);
        List<MrpPegging> rows = new ArrayList<>(calculation.peggingLinks().size());

        for (PeggingLink link : calculation.peggingLinks()) {
            Long componentResultId = resultIdOf(link.component(), resultIds);

            Long sourceId;
            Long parentItemId;
            if (link.source().isDemandRoot()) {
                sourceId = link.source().referenceId();
                parentItemId = null;
            } else {
                sourceId = resultIdOf(link.source(), resultIds);
                parentItemId = link.source().itemId();
            }

            rows.add(MrpPegging.of(componentResultId, link, sourceId, parentItemId,
                    representativePath(link, upstream), policy.storageScale()));
        }
        peggingRepository.saveAll(rows);
        return rows.size();
    }

    private Long resultIdOf(PeggingNode node, Map<MrpResult.Key, Long> resultIds) {
        Long id = resultIds.get(new MrpResult.Key(node.itemId(), node.requireDate()));
        if (id == null) {
            throw new IllegalStateException("no mrp_result row for pegging node: " + node);
        }
        return id;
    }

    /**
     * 뿌리까지의 대표 경로를 문자열로 만든다.
     *
     * <p>각 단계에서 <b>기여가 가장 큰 상위</b>를 따라간다. 다이아몬드 구조에서는 경로가
     * 여러 개이고 그 전체는 저장된 행들이 이루는 그래프다. 이 문자열은 화면에 한 줄로
     * 보여주기 위한 요약이므로, 정확한 배분이 필요한 계산에는 쓰지 않는다.
     */
    private String representativePath(PeggingLink link,
                                      Map<PeggingNode, List<PeggingLink>> upstream) {
        List<String> chain = new ArrayList<>();
        chain.add(describe(link.component()));

        PeggingNode current = link.source();
        Set<PeggingNode> visited = new HashSet<>();
        int depth = 0;

        while (current != null && depth++ < MAX_PATH_DEPTH && visited.add(current)) {
            if (current.isDemandRoot()) {
                break;
            }
            chain.add(describe(current));
            current = upstream.getOrDefault(current, List.of()).stream()
                    .max(Comparator.comparing(PeggingLink::quantity))
                    .map(PeggingLink::source)
                    .orElse(null);
        }
        return String.join(PATH_SEPARATOR, chain.reversed());
    }

    /**
     * 경로 원소는 <b>품목 ID</b>다. 표시용 문자열이 아니다.
     *
     * <p>API는 이 경로를 품목 코드 배열로 돌려주는데, 코드를 여기 박아두면 마스터가 바뀔 때
     * 과거 회차의 경로가 깨진 이름을 담게 된다. 최상위 생산계획은 {@code source_id}에
     * 이미 있으므로 경로에는 넣지 않는다 — 명세서의 path 예시도 품목만 담는다.
     */
    private static String describe(PeggingNode node) {
        return String.valueOf(node.referenceId());
    }

    private Map<PeggingNode, List<PeggingLink>> indexByComponent(MrpCalculation calculation) {
        Map<PeggingNode, List<PeggingLink>> index = new LinkedHashMap<>();
        for (PeggingLink link : calculation.peggingLinks()) {
            index.computeIfAbsent(link.component(), key -> new ArrayList<>()).add(link);
        }
        return index;
    }

    /**
     * 예외 저장. 결과 줄에 붙은 코드를 행으로 펼친다.
     *
     * <p>한 줄에 여러 코드가 붙을 수 있고 각각이 다른 조치를 뜻하므로 따로 남긴다.
     */
    private int saveExceptions(Long mrpPlanId, MrpCalculation calculation) {
        List<MrpException> rows = new ArrayList<>();
        for (MrpLine line : calculation.lines()) {
            for (MrpExceptionCode code : line.exceptions()) {
                rows.add(MrpException.of(mrpPlanId, line.itemId(), code, line.requireDate()));
            }
        }
        if (rows.isEmpty()) {
            return 0;
        }
        exceptionRepository.saveAll(rows);
        return rows.size();
    }

    /**
     * @param resultCount    저장된 결과 행 수
     * @param peggingCount   저장된 Pegging 행 수
     * @param exceptionCount 저장된 예외 행 수 (WARN 포함)
     */
    public record WriteSummary(int resultCount, int peggingCount, int exceptionCount) {

        /** 검산용 — 저장이 통째로 비었으면 계산이 아무것도 못 했다는 뜻이다. */
        public boolean isEmpty() {
            return resultCount == 0;
        }

        public BigDecimal ratioPeggedPerResult() {
            return resultCount == 0
                    ? BigDecimal.ZERO
                    : BigDecimal.valueOf(peggingCount)
                            .divide(BigDecimal.valueOf(resultCount), 2,
                                    java.math.RoundingMode.HALF_UP);
        }
    }
}
