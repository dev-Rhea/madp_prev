package com.madp.domain.scm.application;

import com.madp.common.api.ItemQueryPort;
import com.madp.common.api.dto.ItemInfo;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.common.web.response.CursorResponse;
import com.madp.domain.scm.api.dto.MrpDtos.MrpExceptionResponse;
import com.madp.domain.scm.api.dto.MrpDtos.MrpExecutionResponse;
import com.madp.domain.scm.api.dto.MrpDtos.MrpResultDetail;
import com.madp.domain.scm.api.dto.MrpDtos.MrpResultSummary;
import com.madp.domain.scm.api.dto.MrpDtos.PeggingEntry;
import com.madp.domain.scm.api.dto.MrpDtos.PeggingResponse;
import com.madp.domain.scm.domain.entity.MrpPegging;
import com.madp.domain.scm.domain.entity.MrpResult;
import com.madp.domain.scm.domain.repository.MrpQueryRepository;
import com.madp.domain.scm.domain.vo.MrpExecutionSearchCondition;
import com.madp.domain.scm.domain.vo.MrpResultCursor;
import com.madp.domain.scm.domain.vo.MrpResultSearchCondition;
import com.madp.domain.scm.domain.vo.MrpSeverity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.madp.domain.scm.api.dto.MrpDtos.sourceTypeLabel;

/**
 * MRP 결과 조회. API 명세서 4.3.
 *
 * <p>계산은 하지 않는다. 저장된 회차를 읽어 화면이 쓸 형태로 옮기는 것이 전부다.
 * <b>위험도를 여기서 다시 판정하지 않는 것이 중요하다</b> — 저장 시점에 굳힌 값을 그대로
 * 돌려줘야 어제 회차와 오늘 회차를 비교할 수 있다.
 */
@Service
@Transactional(readOnly = true)
public class MrpResultQueryService {

    /** 한 페이지 최대 건수. 커서 페이징이라도 상한은 필요하다. */
    private static final int MAX_PAGE_SIZE = 500;

    /** 실행 이력 조회 상한. 운영자가 훑는 목록이라 페이징 없이 상한만 둔다. */
    private static final int MAX_EXECUTIONS = 200;

    private final MrpQueryRepository queryRepository;
    private final ItemQueryPort itemQueryPort;

    public MrpResultQueryService(MrpQueryRepository queryRepository,
                                 @ScmMasterData ItemQueryPort itemQueryPort) {
        this.queryRepository = queryRepository;
        this.itemQueryPort = itemQueryPort;
    }

    /**
     * 결과 목록.
     *
     * <p><b>다음 페이지 유무는 한 건 더 읽어서 판정한다.</b> 별도 count 쿼리를 돌리면
     * 대량 목록에서 그 집계가 조회보다 비싸진다. 커서 페이징에서 전체 건수는 어차피
     * 보여줄 수 없다.
     */
    public CursorResponse<MrpResultSummary> searchResults(MrpResultSearchCondition condition,
                                                          String cursor, int size) {
        int limit = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        List<MrpResult> rows = queryRepository.searchResults(
                condition, MrpResultCursor.decode(cursor), limit + 1);

        boolean hasNext = rows.size() > limit;
        List<MrpResult> page = hasNext ? rows.subList(0, limit) : rows;
        List<MrpResultSummary> content = page.stream().map(MrpResultSummary::from).toList();

        if (!hasNext) {
            return CursorResponse.last(content);
        }
        MrpResult last = page.getLast();
        return CursorResponse.of(content,
                new MrpResultCursor(last.getRequireDate(), last.getId()).encode());
    }

    /**
     * @throws BusinessException 결과 없음 (ERR_SC_064)
     */
    public MrpResultDetail findResult(Long mrpResultId) {
        return MrpResultDetail.from(loadResult(mrpResultId));
    }

    /**
     * Pegging 트리.
     *
     * <p>저장된 경로는 품목 ID 체인이다. 여기서 코드로 옮긴다 — 저장 시점에 코드를 박으면
     * 마스터가 바뀔 때 과거 회차의 경로가 깨진 이름을 담게 된다.
     *
     * <p>경로에 등장하는 품목을 <b>한 번에</b> 읽는다. 줄마다 조회하면 다단계 BOM에서
     * 그대로 N+1이 된다.
     *
     * @throws BusinessException 결과 없음 (ERR_SC_064)
     */
    public PeggingResponse findPegging(Long mrpResultId) {
        MrpResult target = loadResult(mrpResultId);
        List<MrpPegging> links = queryRepository.findPeggingByResultId(mrpResultId);

        Map<Long, String> codes = resolveItemCodes(links);
        List<PeggingEntry> entries = new ArrayList<>(links.size());
        BigDecimal total = BigDecimal.ZERO;

        for (MrpPegging link : links) {
            entries.add(new PeggingEntry(
                    sourceTypeLabel(link.getSourceType()),
                    link.getSourceId(),
                    link.getParentItemId(),
                    target.getItemCode(),
                    link.getQty(),
                    toCodePath(link.getPath(), codes)));
            total = total.add(link.getQty());
        }
        return new PeggingResponse(mrpResultId, target.getItemCode(), total, entries);
    }

    public List<MrpExceptionResponse> searchExceptions(Long mrpPlanId, MrpSeverity severity) {
        return queryRepository.searchExceptions(mrpPlanId, severity).stream()
                .map(MrpExceptionResponse::from)
                .toList();
    }

    public List<MrpExecutionResponse> searchExecutions(MrpExecutionSearchCondition condition) {
        return queryRepository.searchExecutions(condition, MAX_EXECUTIONS).stream()
                .map(MrpExecutionResponse::from)
                .toList();
    }

    private MrpResult loadResult(Long mrpResultId) {
        return queryRepository.findResultById(mrpResultId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_SC_064)
                        .with("mrpResultId", mrpResultId));
    }

    /** 모든 경로에 등장하는 품목 ID를 모아 한 번에 조회한다. */
    private Map<Long, String> resolveItemCodes(List<MrpPegging> links) {
        Set<Long> itemIds = new LinkedHashSet<>();
        for (MrpPegging link : links) {
            pathIds(link.getPath()).forEach(itemIds::add);
            if (link.getParentItemId() != null) {
                itemIds.add(link.getParentItemId());
            }
        }
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        return itemQueryPort.findAllByIds(new ArrayList<>(itemIds)).stream()
                .collect(Collectors.toMap(ItemInfo::itemId, ItemInfo::itemCode,
                        (first, second) -> first));
    }

    /**
     * 경로 문자열을 품목 코드 배열로.
     *
     * <p>삭제된 품목이라 코드를 찾지 못하면 ID를 그대로 남긴다. 경로에서 원소를 빼버리면
     * 단계가 사라져 역추적이 틀린 모양이 된다.
     */
    private List<String> toCodePath(String path, Map<Long, String> codes) {
        return pathIds(path)
                .map(id -> codes.getOrDefault(id, String.valueOf(id)))
                .toList();
    }

    private static java.util.stream.Stream<Long> pathIds(String path) {
        if (path == null || path.isBlank()) {
            return java.util.stream.Stream.of();
        }
        return Arrays.stream(path.split(MrpResultWriter.PATH_SEPARATOR))
                .map(String::trim)
                .filter(token -> !token.isEmpty())
                .map(Function.identity())
                .map(MrpResultQueryService::parseIdOrNull)
                .filter(java.util.Objects::nonNull);
    }

    private static Long parseIdOrNull(String token) {
        try {
            return Long.valueOf(token);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
