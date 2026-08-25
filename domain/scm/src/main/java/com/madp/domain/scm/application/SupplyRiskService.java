package com.madp.domain.scm.application;

import com.madp.common.jpa.CacheNames;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.common.web.response.PageResponse;
import com.madp.domain.scm.domain.entity.MrpPlan;
import com.madp.domain.scm.domain.repository.MrpPlanRepository;
import com.madp.domain.scm.domain.repository.SupplyRiskQueryRepository;
import com.madp.domain.scm.domain.vo.SupplyRisk;
import com.madp.domain.scm.domain.vo.SupplyRiskSearchCondition;
import com.madp.domain.scm.domain.vo.SupplyRiskSummary;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * 자재 공급 위험 조회. API 명세서 4.4.
 *
 * <h2>판정을 조회 시점에 다시 낸다</h2>
 * {@code mrp_result.risk_level}은 그 회차를 돌린 날 기준으로 굳어 있다. 감사와 회차
 * 비교에는 그게 맞지만, 위험도 화면이 답해야 하는 질문은 <b>"지금 발주해도 늦는가"</b>다.
 * 판정 재료가 전부 결과 행에 있으므로 오늘 기준으로 다시 낸다. 저장값은 건드리지 않고
 * 함께 실어 보내 "계획 이후 상황이 나빠졌다"를 화면이 짚을 수 있게 한다.
 *
 * <h2>캐시 키에 회차 ID를 넣는 이유</h2>
 * ERD의 키 설계는 {@code scm:risk:{itemId}}이지만 그대로 쓰면 두 가지가 깨진다.
 * <ul>
 *   <li>조회 구간이 다른 두 요청이 서로의 결과를 받는다</li>
 *   <li>MRP를 새로 돌려도 TTL이 만료될 때까지 낡은 위험도가 나간다</li>
 * </ul>
 * 회차 ID와 구간을 키에 넣으면 <b>새 회차는 자연히 캐시 미스</b>가 되어 무효화 코드가
 * 아예 필요 없어진다. TTL 10분은 정확성이 아니라 메모리 상한 역할만 한다.
 *
 * <p>목록은 캐싱하지 않는다. 필터 조합이 사실상 무한해서 적중률이 나오지 않고,
 * 계획자가 실제로 반복해서 여는 것은 특정 부품의 상세다.
 */
@Service
@Transactional(readOnly = true)
public class SupplyRiskService {

    /** 한 페이지 최대 건수. 위험도 화면은 작업 목록이라 크게 잡을 이유가 없다. */
    private static final int MAX_PAGE_SIZE = 200;

    private final SupplyRiskQueryRepository riskRepository;
    private final MrpPlanRepository mrpPlanRepository;
    private final Clock clock;

    public SupplyRiskService(SupplyRiskQueryRepository riskRepository,
                             MrpPlanRepository mrpPlanRepository,
                             Clock clock) {
        this.riskRepository = riskRepository;
        this.mrpPlanRepository = mrpPlanRepository;
        this.clock = clock;
    }

    /**
     * 위험 줄 목록. 급한 것부터 나온다.
     *
     * @throws BusinessException 볼 회차가 없음 (ERR_SC_068)
     */
    public PageResponse<SupplyRisk> search(SupplyRiskSearchCondition condition,
                                           int page, int size) {
        SupplyRiskSearchCondition pinned = condition.pinnedTo(resolvePlanId(condition));
        LocalDate today = LocalDate.now(clock);

        int limit = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        long offset = (long) Math.max(page, 0) * limit;

        List<SupplyRisk> content = riskRepository.search(pinned, today, offset, limit);
        long total = riskRepository.count(pinned, today);

        return PageResponse.of(content, Math.max(page, 0), limit, total);
    }

    /**
     * 부품 하나의 위험 상세.
     *
     * <p>회차·구간까지 키에 담는다. {@code itemId}만으로 캐싱하면 구간이 다른 요청끼리
     * 결과를 주고받는다.
     *
     * @throws BusinessException 볼 회차가 없음 (ERR_SC_068), 결과 없음 (ERR_SC_064)
     */
    @Cacheable(cacheNames = CacheNames.SUPPLY_RISK,
            key = "#mrpPlanId + ':' + #itemId + ':' + #from + ':' + #to",
            condition = "#mrpPlanId != null")
    public SupplyRiskSummary findByItem(Long mrpPlanId, Long itemId,
                                        LocalDate from, LocalDate to) {
        Long resolved = mrpPlanId != null ? mrpPlanId : latestFinishedPlanId();
        List<SupplyRisk> lines = riskRepository.findByItem(
                resolved, itemId, from, to, LocalDate.now(clock));

        if (lines.isEmpty()) {
            throw new BusinessException(ErrorCode.ERR_SC_064)
                    .with("itemId", itemId)
                    .with("mrpPlanId", resolved);
        }
        return SupplyRiskSummary.of(itemId, lines);
    }

    /**
     * 컨트롤러가 회차를 먼저 확정해 캐시가 걸리게 한다.
     *
     * <p>{@code findByItem}의 {@code condition}이 {@code mrpPlanId != null}인 이유가
     * 이것이다 — null인 채로 들어오면 "최신 회차"라는 키가 시간에 따라 다른 데이터를
     * 가리키게 되어 캐시가 거짓말을 한다.
     */
    public Long latestFinishedPlanId() {
        return mrpPlanRepository.findLatestFinished()
                .map(MrpPlan::getId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_SC_068)
                        .with("reason", "no finished MRP run"));
    }

    private Long resolvePlanId(SupplyRiskSearchCondition condition) {
        return condition.mrpPlanId() != null ? condition.mrpPlanId() : latestFinishedPlanId();
    }
}
