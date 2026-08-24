package com.madp.domain.scm.domain.repository;

import com.madp.domain.scm.domain.entity.MrpException;
import com.madp.domain.scm.domain.entity.MrpPegging;
import com.madp.domain.scm.domain.entity.MrpPlan;
import com.madp.domain.scm.domain.entity.MrpResult;
import com.madp.domain.scm.domain.vo.MrpExecutionSearchCondition;
import com.madp.domain.scm.domain.vo.MrpResultCursor;
import com.madp.domain.scm.domain.vo.MrpResultSearchCondition;
import com.madp.domain.scm.domain.vo.MrpSeverity;

import java.util.List;
import java.util.Optional;

/**
 * MRP 조회 전용 저장소.
 *
 * <p>저장 쪽({@link MrpResultRepository} 등)과 분리한 이유는 <b>읽기의 요구가 다르기</b>
 * 때문이다. 저장은 벌크 삽입 하나면 되지만 조회는 필터·정렬·커서가 붙고 앞으로 더 붙는다.
 * 한 인터페이스에 섞으면 쓰기 계약이 조회 사정에 끌려다닌다.
 */
public interface MrpQueryRepository {

    /**
     * 결과 목록. <b>커서 페이징이다.</b>
     *
     * <p>{@code OFFSET}은 앞의 행을 실제로 읽고 버리므로 10만 행 뒤 페이지에서 무너진다.
     * MRP 결과는 품목 수 × 소요일 수만큼 나오는 대표적인 대량 목록이다.
     *
     * @param cursor 이전 페이지의 마지막 위치. null이면 첫 페이지
     * @param limit  가져올 최대 건수. 다음 페이지 유무 판정은 호출자가 한 건 더 요청해 처리한다
     */
    List<MrpResult> searchResults(MrpResultSearchCondition condition,
                                  MrpResultCursor cursor, int limit);

    Optional<MrpResult> findResultById(Long mrpResultId);

    /** 결과 행 하나의 직접 출처. 기여가 큰 순으로 정렬된다. */
    List<MrpPegging> findPeggingByResultId(Long mrpResultId);

    List<MrpException> searchExceptions(Long mrpPlanId, MrpSeverity severity);

    List<MrpPlan> searchExecutions(MrpExecutionSearchCondition condition, int limit);
}
