package com.madp.domain.scm.infrastructure.persistence;

import com.madp.domain.scm.domain.entity.MrpException;
import com.madp.domain.scm.domain.entity.MrpPegging;
import com.madp.domain.scm.domain.entity.MrpPlan;
import com.madp.domain.scm.domain.entity.MrpResult;
import com.madp.domain.scm.domain.entity.QMrpException;
import com.madp.domain.scm.domain.entity.QMrpPegging;
import com.madp.domain.scm.domain.entity.QMrpPlan;
import com.madp.domain.scm.domain.entity.QMrpResult;
import com.madp.domain.scm.domain.repository.MrpQueryRepository;
import com.madp.domain.scm.domain.vo.MrpExecutionSearchCondition;
import com.madp.domain.scm.domain.vo.MrpResultCursor;
import com.madp.domain.scm.domain.vo.MrpResultSearchCondition;
import com.madp.domain.scm.domain.vo.MrpSeverity;
import com.querydsl.core.BooleanBuilder;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/**
 * MRP 조회 구현.
 *
 * <p>필터가 여럿이고 커서 조건이 복합 비교라 {@code ScmRepositoryAdapters}에 얹지 않고
 * 클래스로 뺐다.
 */
@Repository
public class MrpQueryDsl implements MrpQueryRepository {

    private static final QMrpResult result = QMrpResult.mrpResult;
    private static final QMrpPegging pegging = QMrpPegging.mrpPegging;
    private static final QMrpException exception = QMrpException.mrpException;
    private static final QMrpPlan plan = QMrpPlan.mrpPlan;

    private final JPAQueryFactory queryFactory;

    public MrpQueryDsl(JPAQueryFactory queryFactory) {
        this.queryFactory = queryFactory;
    }

    @Override
    public List<MrpResult> searchResults(MrpResultSearchCondition condition,
                                         MrpResultCursor cursor, int limit) {
        return queryFactory.selectFrom(result)
                .where(resultFilter(condition), after(cursor))
                .orderBy(result.requireDate.asc(), result.id.asc())
                .limit(limit)
                .fetch();
    }

    /**
     * 커서 이후의 행.
     *
     * <p><b>{@code (require_date, id) > (?, ?)}를 풀어 쓴 형태다.</b> 날짜만 비교하면
     * 같은 날짜의 나머지 행이 통째로 누락되고, 날짜를 {@code >=}로 바꾸면 이미 읽은 행이
     * 다시 나온다. 같은 날짜에서는 PK로 이어 붙여야 한다.
     */
    private BooleanExpression after(MrpResultCursor cursor) {
        if (cursor == null) {
            return null;
        }
        return result.requireDate.gt(cursor.requireDate())
                .or(result.requireDate.eq(cursor.requireDate())
                        .and(result.id.gt(cursor.mrpResultId())));
    }

    private BooleanBuilder resultFilter(MrpResultSearchCondition condition) {
        BooleanBuilder builder = new BooleanBuilder();
        if (condition.mrpPlanId() != null) {
            builder.and(result.mrpPlanId.eq(condition.mrpPlanId()));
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
            builder.and(result.riskLevel.eq(condition.riskLevel()));
        }
        if (condition.orderType() != null) {
            builder.and(result.orderType.eq(condition.orderType()));
        }
        return builder;
    }

    @Override
    public Optional<MrpResult> findResultById(Long mrpResultId) {
        return Optional.ofNullable(queryFactory.selectFrom(result)
                .where(result.id.eq(mrpResultId))
                .fetchOne());
    }

    @Override
    public List<MrpPegging> findPeggingByResultId(Long mrpResultId) {
        return queryFactory.selectFrom(pegging)
                .where(pegging.mrpResultId.eq(mrpResultId))
                .orderBy(pegging.qty.desc(), pegging.id.asc())
                .fetch();
    }

    @Override
    public List<MrpException> searchExceptions(Long mrpPlanId, MrpSeverity severity) {
        BooleanBuilder builder = new BooleanBuilder();
        if (mrpPlanId != null) {
            builder.and(exception.mrpPlanId.eq(mrpPlanId));
        }
        if (severity != null) {
            builder.and(exception.severity.eq(severity));
        }
        return queryFactory.selectFrom(exception)
                .where(builder)
                // ERROR가 먼저 온다. enum 선언 순서가 WARN, ERROR이므로 내림차순이다
                .orderBy(exception.severity.desc(),
                        exception.itemId.asc(),
                        exception.requireDate.asc())
                .fetch();
    }

    @Override
    public List<MrpPlan> searchExecutions(MrpExecutionSearchCondition condition, int limit) {
        BooleanBuilder builder = new BooleanBuilder();
        if (condition.from() != null) {
            builder.and(plan.startedAt.goe(startOfDay(condition.from())));
        }
        if (condition.to() != null) {
            // to 당일에 실행된 회차도 포함해야 한다 — 다음날 0시 직전까지
            builder.and(plan.startedAt.lt(startOfDay(condition.to().plusDays(1))));
        }
        if (condition.status() != null) {
            builder.and(plan.status.eq(condition.status()));
        }
        return queryFactory.selectFrom(plan)
                .where(builder)
                .orderBy(plan.startedAt.desc(), plan.id.desc())
                .limit(limit)
                .fetch();
    }

    /**
     * 날짜를 시각으로 바꾼다.
     *
     * <p>{@code started_at}은 {@code Instant}인데 조회 조건은 날짜다. UTC로 고정한 이유는
     * 배치 실행 시각이 Plant 로컬이 아니라 시스템 시각이기 때문이다 — 소요일과 달리
     * 어느 공장의 달력인지를 따질 대상이 아니다.
     */
    private static java.time.Instant startOfDay(LocalDate date) {
        return date.atTime(LocalTime.MIDNIGHT).toInstant(ZoneOffset.UTC);
    }
}
