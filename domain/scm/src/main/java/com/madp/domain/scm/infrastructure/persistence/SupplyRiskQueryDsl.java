package com.madp.domain.scm.infrastructure.persistence;

import com.madp.domain.scm.domain.entity.QMrpResult;
import com.madp.domain.scm.domain.repository.SupplyRiskQueryRepository;
import com.madp.domain.scm.domain.vo.RiskLevel;
import com.madp.domain.scm.domain.vo.SupplyRisk;
import com.madp.domain.scm.domain.vo.SupplyRiskSearchCondition;
import com.querydsl.core.BooleanBuilder;
import com.querydsl.core.Tuple;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.CaseBuilder;
import com.querydsl.core.types.dsl.Expressions;
import com.querydsl.core.types.dsl.NumberExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

/**
 * 위험도 조회 구현. {@code mrp_result}에서 파생한다.
 *
 * <h2>판정을 SQL로 표현하는 이유</h2>
 * 위험도는 조회 시점의 오늘 기준으로 다시 낸다. 이걸 조회 후 메모리에서 계산하면
 * <b>필터도 정렬도 페이징도 성립하지 않는다</b> — "HIGH만 20건"을 뽑으려면 전체를 읽어
 * 걸러야 하고, 그건 대량 결과에서 그대로 무너진다. 그래서 같은 판정식을 CASE로 옮겨
 * WHERE·ORDER BY·LIMIT이 DB에서 끝나게 한다.
 *
 * <p><b>판정식이 {@link RiskLevel#of}와 두 곳에 존재한다.</b> 이건 실제 위험이다 —
 * 한쪽만 고치면 목록의 필터와 저장된 값이 소리 없이 갈라진다. Java 쪽 진리표는
 * {@code RiskLevelTest}가 고정하지만, <b>이 CASE 식이 같은 답을 내는지는 DB 없이
 * 확인할 수 없다.</b> 통합 테스트로 대조해야 하는 지점이며 그전까지는 미검증이다.
 *
 * <p>두 곳의 조건 순서를 일부러 똑같이 배열해 두었다. 나란히 놓고 읽을 수 있어야 한다.
 *
 * <h2>{@code CASE}의 결과값을 파라미터로 보내면 Hibernate 7이 거부한다</h2>
 * 처음에는 {@code SELECT}에 {@code CASE WHEN … THEN RiskLevel.HIGH …}를 두고, 정렬에도
 * {@code THEN 0/1/2}를 썼다. Querydsl은 이 상수들을 바인드 파라미터로 내보내는데,
 * {@code THEN} 자리의 파라미터는 비교할 컬럼이 없어 타입을 추론할 수 없다.
 *
 * <pre>
 * ConversionException: Could not determine ValueMapping for SqmParameter: SqmPositionalParameter(3)
 * </pre>
 *
 * <p><b>위험도 조회 API는 목록·품목별 모두 한 번도 동작한 적이 없다.</b> 앱을 실제로 띄워
 * 호출했을 때 매번 500이었고, 이 클래스를 검증하려던 {@code SupplyRiskSqlConsistencyTest}는
 * 처음 돌린 날 8건 모두 이 예외로 실패했다. DB 없이 작성만 되어 있던 테스트였다.
 *
 * <p>그래서 <b>표시값은 Java에서</b> 낸다 — 행마다 {@link RiskLevel#of}를 부른다. 필터·정렬은
 * 위의 이유로 여전히 SQL이어야 하므로 조건식은 SQL에 남기고, 정렬 가중치는 파라미터가
 * 아니라 리터럴로 렌더링한다. 판정식이 두 곳에 있다는 사실은 그대로이고, 그 대조가
 * 통합 테스트의 몫이다.
 */
@Repository
public class SupplyRiskQueryDsl implements SupplyRiskQueryRepository {

    /** MEDIUM 판정 기준. ERD의 "오늘 + 7일". */
    private static final int MEDIUM_THRESHOLD_DAYS = 7;

    /** CASE가 내는 정렬 가중치. 작을수록 심각하다 — enum 선언 순서와 같다. */
    private static final int WEIGHT_HIGH = 0;
    private static final int WEIGHT_MEDIUM = 1;
    private static final int WEIGHT_LOW = 2;

    private static final QMrpResult result = QMrpResult.mrpResult;

    private final JPAQueryFactory queryFactory;

    public SupplyRiskQueryDsl(JPAQueryFactory queryFactory) {
        this.queryFactory = queryFactory;
    }

    @Override
    public List<SupplyRisk> search(SupplyRiskSearchCondition condition, LocalDate today,
                                   long offset, int limit) {
        return queryFactory
                .select(COLUMNS)
                .from(result)
                .where(filter(condition, today))
                // 급한 것부터. 같은 위험도면 발주일이 빠른 순
                .orderBy(riskWeight(today).asc(),
                        result.orderReleaseDate.asc().nullsFirst(),
                        result.itemId.asc())
                .offset(offset)
                .limit(limit)
                .fetch()
                .stream()
                .map(row -> toRisk(row, today))
                .toList();
    }

    @Override
    public long count(SupplyRiskSearchCondition condition, LocalDate today) {
        Long total = queryFactory.select(result.count())
                .from(result)
                .where(filter(condition, today))
                .fetchOne();
        return total == null ? 0L : total;
    }

    @Override
    public List<SupplyRisk> findByItem(Long mrpPlanId, Long itemId,
                                       LocalDate from, LocalDate to, LocalDate today) {
        BooleanBuilder where = new BooleanBuilder()
                .and(result.mrpPlanId.eq(mrpPlanId))
                .and(result.itemId.eq(itemId));
        if (from != null) {
            where.and(result.requireDate.goe(from));
        }
        if (to != null) {
            where.and(result.requireDate.loe(to));
        }
        return queryFactory
                .select(COLUMNS)
                .from(result)
                .where(where)
                .orderBy(result.requireDate.asc())
                .fetch()
                .stream()
                .map(row -> toRisk(row, today))
                .toList();
    }

    /** 위험 줄을 만드는 데 필요한 컬럼. 순서가 {@link #toRisk}의 읽는 순서다. */
    private static final com.querydsl.core.types.Expression<?>[] COLUMNS = {
            result.itemId, result.itemCode, result.itemType,
            result.requireDate, result.orderReleaseDate, result.orderType,
            result.leadTimeDays, result.netRequirement, result.plannedOrderQty,
            result.onHand, result.safetyStock, result.riskLevel};

    /**
     * 결과 행을 위험 줄로 옮긴다.
     *
     * <p>저장된 {@code risk_level}도 함께 싣는다 — 재판정 값과 비교하면 "계획 이후
     * 상황이 나빠졌다"를 화면이 표시할 수 있다.
     *
     * <p>재판정 값은 {@link RiskLevel#of} — 저장할 때 쓴 바로 그 함수다. 아래 {@code isHigh} ·
     * {@code isMedium}은 같은 규칙을 필터·정렬용으로 옮긴 것이다.
     */
    private static SupplyRisk toRisk(Tuple row, LocalDate today) {
        java.math.BigDecimal onHand = row.get(result.onHand);
        java.math.BigDecimal safetyStock = row.get(result.safetyStock);
        boolean belowSafetyStock = safetyStock != null && safetyStock.signum() > 0
                && onHand != null && onHand.compareTo(safetyStock) < 0;
        LocalDate orderReleaseDate = row.get(result.orderReleaseDate);

        return new SupplyRisk(
                row.get(result.itemId), row.get(result.itemCode), row.get(result.itemType),
                row.get(result.requireDate), orderReleaseDate, row.get(result.orderType),
                row.get(result.leadTimeDays), row.get(result.netRequirement),
                row.get(result.plannedOrderQty), onHand, safetyStock,
                RiskLevel.of(orderReleaseDate, belowSafetyStock, today, MEDIUM_THRESHOLD_DAYS),
                row.get(result.riskLevel));
    }

    /** 정렬용 가중치. enum 값으로는 심각도 순 정렬이 되지 않으므로 숫자로 편다. */
    private NumberExpression<Integer> riskWeight(LocalDate today) {
        return new CaseBuilder()
                .when(isHigh(today)).then(literal(WEIGHT_HIGH))
                .when(isMedium(today)).then(literal(WEIGHT_MEDIUM))
                .otherwise(literal(WEIGHT_LOW));
    }

    /** {@code THEN}에 파라미터가 아니라 리터럴을 둔다 — 클래스 주석 참고. */
    private static NumberExpression<Integer> literal(int value) {
        return Expressions.numberTemplate(Integer.class, String.valueOf(value));
    }

    private BooleanExpression isHigh(LocalDate today) {
        return result.orderReleaseDate.isNull()
                .or(result.orderReleaseDate.lt(today))
                .or(belowSafetyStock());
    }

    /**
     * HIGH 조건을 뺀 MEDIUM. CASE는 위에서부터 평가되므로 중복을 걱정하지 않아도 되지만,
     * {@code riskWeight}와 필터에서 각각 쓰이므로 식 자체는 독립적으로 옳아야 한다.
     */
    private BooleanExpression isMedium(LocalDate today) {
        return result.orderReleaseDate.isNotNull()
                .and(result.orderReleaseDate.goe(today))
                .and(result.orderReleaseDate.loe(today.plusDays(MEDIUM_THRESHOLD_DAYS)))
                .and(belowSafetyStock().not());
    }

    /** 안전재고를 둔 품목만 해당한다. 0이면 미달이라는 개념이 없다. */
    private BooleanExpression belowSafetyStock() {
        return result.safetyStock.gt(java.math.BigDecimal.ZERO)
                .and(result.onHand.lt(result.safetyStock));
    }

    private BooleanBuilder filter(SupplyRiskSearchCondition condition, LocalDate today) {
        BooleanBuilder builder = new BooleanBuilder();
        if (condition.mrpPlanId() != null) {
            builder.and(result.mrpPlanId.eq(condition.mrpPlanId()));
        }
        if (condition.itemId() != null) {
            builder.and(result.itemId.eq(condition.itemId()));
        }
        if (condition.itemType() != null) {
            builder.and(result.itemType.eq(condition.itemType()));
        }
        if (condition.from() != null) {
            builder.and(result.requireDate.goe(condition.from()));
        }
        if (condition.to() != null) {
            builder.and(result.requireDate.loe(condition.to()));
        }
        if (condition.riskLevel() != null) {
            builder.and(riskPredicate(condition.riskLevel(), today));
        }
        return builder;
    }

    private BooleanExpression riskPredicate(RiskLevel level, LocalDate today) {
        return switch (level) {
            case HIGH -> isHigh(today);
            case MEDIUM -> isMedium(today);
            case LOW -> isHigh(today).not().and(isMedium(today).not());
        };
    }
}
