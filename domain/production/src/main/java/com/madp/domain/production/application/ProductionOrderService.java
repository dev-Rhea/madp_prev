package com.madp.domain.production.application;

import com.madp.common.jpa.CacheNames;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.common.web.response.CursorResponse;
import com.madp.domain.production.domain.entity.ProductionOrder;
import com.madp.domain.production.domain.entity.ProductionOrderStatus;
import com.madp.domain.production.domain.repository.ProductionOrderRepository;
import com.madp.domain.production.domain.service.SequenceNumbering;
import com.madp.domain.production.domain.vo.ProductionOrderCursor;
import com.madp.domain.production.domain.vo.ProductionOrderSearchCondition;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * 생산순서 조회·조정. API 명세서 3.3.
 *
 * <h2>목록만 캐싱한다</h2>
 * 라인 담당자가 하루 종일 같은 화면을 새로고침하는 조회다. 순서는 배치가 하루 한 번
 * 만들고 그 뒤로는 드물게 조정되므로 <b>읽기 대 쓰기 비율이 극단적으로 읽기 쪽</b>이다.
 *
 * <p>TTL 30분이지만 <b>정확성은 TTL이 아니라 무효화가 담보한다</b> — 순번을 바꾸거나
 * 상태를 옮기면 즉시 비운다. TTL은 무효화를 놓친 경우의 상한일 뿐이다.
 *
 * <p>단건 조회는 캐싱하지 않는다. 상세를 반복해서 여는 화면이 아니고, 목록 캐시와
 * 단건 캐시가 따로 놀면 같은 오더가 두 값으로 보인다.
 */
@Service
@Transactional(readOnly = true)
public class ProductionOrderService {

    /** 한 페이지 최대 건수. 하루치가 라인당 수백 건이라 한 번에 다 내려도 무리는 없다. */
    private static final int MAX_PAGE_SIZE = 500;

    private final ProductionOrderRepository orderRepository;

    public ProductionOrderService(ProductionOrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    /**
     * 목록. 커서 페이징이다.
     *
     * <p>캐시 키에 커서를 넣는다 — 넣지 않으면 첫 페이지 결과가 모든 페이지에 나간다.
     */
    @Cacheable(cacheNames = CacheNames.PRODUCTION_ORDERS,
            key = "#condition.cacheKey() + ':' + (#cursor ?: '') + ':' + #size")
    public CursorResponse<ProductionOrder> search(ProductionOrderSearchCondition condition,
                                                  String cursor, int size) {
        int limit = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        List<ProductionOrder> rows = orderRepository.search(
                condition, ProductionOrderCursor.decode(cursor), limit + 1);

        boolean hasNext = rows.size() > limit;
        List<ProductionOrder> page = hasNext ? rows.subList(0, limit) : rows;

        if (!hasNext) {
            return CursorResponse.last(page);
        }
        ProductionOrder last = page.getLast();
        return CursorResponse.of(page,
                ProductionOrderCursor.of(last.getSequenceNo(), last.getId()).encode());
    }

    /**
     * @throws BusinessException 오더 없음 (ERR_PP_020)
     */
    public ProductionOrder findById(Long productionOrderId) {
        return orderRepository.findById(productionOrderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERR_PP_020)
                        .with("productionOrderId", productionOrderId));
    }

    /**
     * 순번 변경 — Drag&amp;Drop.
     *
     * <p><b>인접 두 항목의 중간값 하나만 쓴다.</b> 전체 재정렬이 필요 없는 것이 간격
     * 채번을 쓰는 이유다.
     *
     * @param previousSequenceNo 옮길 자리 앞 항목의 순번. 맨 앞이면 0
     * @param nextSequenceNo     옮길 자리 뒤 항목의 순번. 맨 뒤면 null
     * @param expectedVersion    클라이언트가 본 버전
     * @throws BusinessException 오더 없음(ERR_PP_020), 진행 중(ERR_PP_022),
     *                           버전 충돌(ERR_PP_023), 채번 공간 소진(ERR_PP_025)
     */
    @Transactional
    @CacheEvict(cacheNames = CacheNames.PRODUCTION_ORDERS, allEntries = true)
    public ProductionOrder resequence(Long productionOrderId, long previousSequenceNo,
                                      Long nextSequenceNo, long expectedVersion) {
        ProductionOrder order = findById(productionOrderId);
        requireVersion(order, expectedVersion);

        order.resequence(SequenceNumbering.between(previousSequenceNo, nextSequenceNo));

        return saveDetectingConflict(order);
    }

    /**
     * @throws BusinessException 오더 없음(ERR_PP_020), 잘못된 전이(ERR_PP_021),
     *                           버전 충돌(ERR_PP_023)
     */
    @Transactional
    @CacheEvict(cacheNames = CacheNames.PRODUCTION_ORDERS, allEntries = true)
    public ProductionOrder changeStatus(Long productionOrderId, ProductionOrderStatus next,
                                        long expectedVersion) {
        ProductionOrder order = findById(productionOrderId);
        requireVersion(order, expectedVersion);

        order.changeStatus(next);

        return saveDetectingConflict(order);
    }

    /** 라인·일자 전체. 셋업 분석과 재채번이 쓴다. */
    public List<ProductionOrder> findByLineAndDate(Long lineId, LocalDate planDate) {
        return orderRepository.findByLineAndDate(lineId, planDate);
    }

    /**
     * 버전을 먼저 확인한다.
     *
     * <p>JPA의 {@code @Version}은 flush 시점에야 충돌을 알리는데, 그러면 <b>이미 도메인
     * 검증을 통과한 뒤</b>라 "진행 중이라 못 옮긴다"와 "남이 먼저 고쳤다"가 뒤섞인다.
     * 먼저 비교하면 어느 쪽인지 분명해진다.
     *
     * <p>그래도 flush 충돌을 함께 잡는 이유는 이 확인과 저장 사이에도 틈이 있기 때문이다.
     */
    private static void requireVersion(ProductionOrder order, long expectedVersion) {
        Long current = order.getVersion();
        if (current != null && current != expectedVersion) {
            throw conflict(order, expectedVersion);
        }
    }

    private ProductionOrder saveDetectingConflict(ProductionOrder order) {
        try {
            return orderRepository.save(order);
        } catch (ObjectOptimisticLockingFailureException e) {
            throw conflict(order, -1L);
        }
    }

    /**
     * 충돌 응답에 <b>서버의 현재 버전을 담는다.</b> 클라이언트가 재조회 없이 무엇과
     * 부딪혔는지 알 수 있어야 한다.
     */
    private static BusinessException conflict(ProductionOrder order, long yourVersion) {
        return new BusinessException(ErrorCode.ERR_PP_023)
                .with("productionOrderId", order.getId())
                .with("yourVersion", yourVersion)
                .with("currentVersion", order.getVersion());
    }
}
