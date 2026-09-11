package com.madp.domain.scm.infrastructure.persistence;

import com.madp.domain.scm.batch.MrpBatchProperties;
import com.madp.domain.scm.domain.entity.MrpException;
import com.madp.domain.scm.domain.entity.MrpPegging;
import com.madp.domain.scm.domain.entity.MrpPlan;
import com.madp.domain.scm.domain.entity.MrpPlanStatus;
import com.madp.domain.scm.domain.entity.MrpResult;
import com.madp.domain.scm.domain.entity.QMrpException;
import com.madp.domain.scm.domain.entity.QMrpPegging;
import com.madp.domain.scm.domain.entity.QMrpPlan;
import com.madp.domain.scm.domain.entity.QMrpResult;
import com.madp.domain.scm.domain.repository.MrpExceptionRepository;
import com.madp.domain.scm.domain.repository.MrpPeggingRepository;
import com.madp.domain.scm.domain.repository.MrpPlanRepository;
import com.madp.domain.scm.domain.repository.MrpResultRepository;
import com.madp.domain.scm.domain.vo.PeggingSourceType;
import com.querydsl.jpa.impl.JPAQueryFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Optional;

/**
 * MRP 결과 저장소 어댑터.
 *
 * <p>조회 조건이 단순해 Querydsl 클래스를 따로 두지 않는다. SC-30~32 조회 API가
 * 커서 페이징과 필터를 요구하기 시작하면 그때 분리한다.
 */
@Configuration
public class MrpRepositoryAdapters {

    private static final QMrpPlan mrpPlan = QMrpPlan.mrpPlan;
    private static final QMrpResult mrpResult = QMrpResult.mrpResult;
    private static final QMrpPegging mrpPegging = QMrpPegging.mrpPegging;
    private static final QMrpException mrpException = QMrpException.mrpException;

    @Bean
    public MrpPlanRepository mrpPlanRepository(MrpPlanJpaRepository jpa,
                                               JPAQueryFactory queryFactory) {
        return new MrpPlanRepository() {
            @Override
            public MrpPlan save(MrpPlan plan) {
                return jpa.save(plan);
            }

            @Override
            public void linkJobExecution(Long mrpPlanId, Long jobExecutionId) {
                jpa.linkJobExecution(mrpPlanId, jobExecutionId);
            }

            @Override
            public Optional<MrpPlan> findById(Long mrpPlanId) {
                return jpa.findById(mrpPlanId);
            }

            @Override
            public List<MrpPlan> findByProductionPlanId(Long productionPlanId) {
                return queryFactory.selectFrom(mrpPlan)
                        .where(mrpPlan.productionPlanId.eq(productionPlanId))
                        .orderBy(mrpPlan.startedAt.desc(), mrpPlan.id.desc())
                        .fetch();
            }

            @Override
            public Optional<MrpPlan> findLatest(Long productionPlanId) {
                return Optional.ofNullable(queryFactory.selectFrom(mrpPlan)
                        .where(mrpPlan.productionPlanId.eq(productionPlanId))
                        .orderBy(mrpPlan.startedAt.desc(), mrpPlan.id.desc())
                        .fetchFirst());
            }

            @Override
            public Optional<MrpPlan> findLatestFinished() {
                return Optional.ofNullable(queryFactory.selectFrom(mrpPlan)
                        .where(mrpPlan.status.ne(MrpPlanStatus.RUNNING)
                                .and(mrpPlan.status.ne(MrpPlanStatus.FAILED)))
                        .orderBy(mrpPlan.startedAt.desc(), mrpPlan.id.desc())
                        .fetchFirst());
            }
        };
    }

    @Bean
    public MrpResultRepository mrpResultRepository(JPAQueryFactory queryFactory,
                                                   MrpBulkInsert bulkInsert,
                                                   MrpBatchProperties batchProperties) {
        return new MrpResultRepository() {
            @Override
            public List<MrpResult> saveAll(List<MrpResult> results) {
                // JPA가 아니라 JDBC 배치다. 이유는 MrpBulkInsert 주석에 있다
                return bulkInsert.insertResults(results, batchProperties.resultChunk());
            }

            @Override
            public List<MrpResult> findByPlanId(Long mrpPlanId) {
                return queryFactory.selectFrom(mrpResult)
                        .where(mrpResult.mrpPlanId.eq(mrpPlanId))
                        .orderBy(mrpResult.lowLevelCode.asc(),
                                mrpResult.itemId.asc(),
                                mrpResult.requireDate.asc())
                        .fetch();
            }

            @Override
            public int deleteByPlanId(Long mrpPlanId) {
                return (int) queryFactory.delete(mrpResult)
                        .where(mrpResult.mrpPlanId.eq(mrpPlanId))
                        .execute();
            }

            @Override
            public long countByPlanId(Long mrpPlanId) {
                Long total = queryFactory.select(mrpResult.count())
                        .from(mrpResult)
                        .where(mrpResult.mrpPlanId.eq(mrpPlanId))
                        .fetchOne();
                return total == null ? 0L : total;
            }
        };
    }

    @Bean
    public MrpPeggingRepository mrpPeggingRepository(JPAQueryFactory queryFactory,
                                                     MrpBulkInsert bulkInsert,
                                                     MrpBatchProperties batchProperties) {
        return new MrpPeggingRepository() {
            @Override
            public List<MrpPegging> saveAll(List<MrpPegging> links) {
                return bulkInsert.insertPegging(links, batchProperties.resultChunk());
            }

            @Override
            public int deleteByPlanId(Long mrpPlanId) {
                // Pegging은 회차를 직접 들고 있지 않다. 결과 행을 통해 지운다
                return (int) queryFactory.delete(mrpPegging)
                        .where(mrpPegging.mrpResultId.in(
                                com.querydsl.jpa.JPAExpressions.select(mrpResult.id)
                                        .from(mrpResult)
                                        .where(mrpResult.mrpPlanId.eq(mrpPlanId))))
                        .execute();
            }

            @Override
            public List<MrpPegging> findByResultId(Long mrpResultId) {
                return queryFactory.selectFrom(mrpPegging)
                        .where(mrpPegging.mrpResultId.eq(mrpResultId))
                        .orderBy(mrpPegging.qty.desc(), mrpPegging.id.asc())
                        .fetch();
            }

            @Override
            public List<MrpPegging> findByProductionPlanId(Long productionPlanId) {
                return queryFactory.selectFrom(mrpPegging)
                        .where(mrpPegging.sourceType.eq(PeggingSourceType.DEMAND)
                                .and(mrpPegging.sourceId.eq(productionPlanId)))
                        .orderBy(mrpPegging.id.asc())
                        .fetch();
            }
        };
    }

    @Bean
    public MrpExceptionRepository mrpExceptionRepository(JPAQueryFactory queryFactory,
                                                         MrpBulkInsert bulkInsert,
                                                         MrpBatchProperties batchProperties) {
        return new MrpExceptionRepository() {
            @Override
            public List<MrpException> saveAll(List<MrpException> exceptions) {
                return bulkInsert.insertExceptions(exceptions, batchProperties.resultChunk());
            }

            @Override
            public int deleteByPlanId(Long mrpPlanId) {
                return (int) queryFactory.delete(mrpException)
                        .where(mrpException.mrpPlanId.eq(mrpPlanId))
                        .execute();
            }

            @Override
            public List<MrpException> findByPlanId(Long mrpPlanId) {
                return queryFactory.selectFrom(mrpException)
                        .where(mrpException.mrpPlanId.eq(mrpPlanId))
                        .orderBy(mrpException.severity.asc(),
                                mrpException.itemId.asc(),
                                mrpException.requireDate.asc())
                        .fetch();
            }
        };
    }
}
