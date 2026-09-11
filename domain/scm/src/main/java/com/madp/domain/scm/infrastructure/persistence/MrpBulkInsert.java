package com.madp.domain.scm.infrastructure.persistence;

import com.madp.domain.scm.domain.entity.MrpException;
import com.madp.domain.scm.domain.entity.PeggingSourceTypeConverter;
import com.madp.domain.scm.domain.entity.MrpPegging;
import com.madp.domain.scm.domain.entity.MrpResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

/**
 * MRP 결과의 대량 insert. <b>JPA를 거치지 않는다.</b>
 *
 * <h2>왜 JPA로 쓰지 않는가</h2>
 * 한 회차가 50만 행을 만든다. JPA로 쓰면 두 가지가 겹쳐 무너진다.
 *
 * <ol>
 *   <li><b>IDENTITY는 배치를 원천 봉쇄한다.</b> Hibernate가 생성 키를 받아야 하므로 매 행마다
 *       즉시 insert를 날린다 — 묶을 수가 없다. 그래서 시퀀스로 바꿨다</li>
 *   <li>시퀀스로 바꿔도 영속성 컨텍스트가 50만 개의 엔티티를 들고 있게 된다. 더티 체킹과
 *       1차 캐시가 계산보다 많은 메모리와 시간을 먹는다</li>
 * </ol>
 *
 * <p>이 행들은 <b>한 번 쓰고 다시 수정하지 않는다.</b> 영속성 컨텍스트가 해주는 일이
 * 하나도 필요 없는 데이터다. 그래서 JDBC로 직접 쓴다.
 *
 * <h2>ID를 미리 뽑는다</h2>
 * Pegging이 {@code mrp_result_id}를 가리키므로 결과 행의 ID가 저장 전에 필요하다.
 * 시퀀스에서 필요한 만큼 한 번에 뽑아 두면 <b>되읽기가 사라진다.</b>
 *
 * <pre>
 *   SELECT nextval('mrp_result_seq') FROM generate_series(1, ?)
 * </pre>
 *
 * <p>Pegging과 예외도 같은 방식으로 미리 뽑는다. 한때 SQL 안에서 {@code nextval}을
 * 불렀지만 그럴 수 없다 — 같은 시퀀스를 JPA가 {@code allocationSize=500}으로 블록
 * 단위로 쓰기 때문에, 낱개로 뽑은 값은 남의 블록 마지막 번호와 겹친다.
 * 자세한 근거는 {@link #allocateIds}에 있다.
 *
 * <h2>reWriteBatchedInserts</h2>
 * {@code batchUpdate}는 같은 SQL을 N번 보낸다. PostgreSQL JDBC 드라이버의
 * {@code reWriteBatchedInserts=true}는 이것을 <b>다중 VALUES 한 문장</b>으로 다시 쓴다.
 *
 * <pre>
 *   INSERT INTO t VALUES (?)   × 1000     →     INSERT INTO t VALUES (?),(?),...(?)
 * </pre>
 *
 * <p>애플리케이션 코드가 아니라 데이터소스 URL 설정이다. 자세한 내용은
 * {@code scripts/README.md}에 있다. <b>이 클래스만 넣고 그 옵션을 빠뜨리면 개선 폭이
 * 절반 이하로 줄어든다</b> — 두 가지는 함께 가야 한다.
 */
@Component
public class MrpBulkInsert {

    private static final Logger log = LoggerFactory.getLogger(MrpBulkInsert.class);

    /** JPA를 거치지 않으므로 컨버터를 직접 쓴다. 저장 값은 ERD 표기와 같아야 한다. */
    private static final PeggingSourceTypeConverter SOURCE_TYPE = new PeggingSourceTypeConverter();

    /**
     * 시퀀스 블록 크기. 엔티티의 {@code allocationSize}, DDL의 {@code INCREMENT BY}와
     * <b>셋이 같아야 한다.</b> 하나만 바꾸면 ID가 충돌한다.
     */
    private static final int ID_BLOCK = 500;

    private static final String ALLOCATE_RESULT_BLOCKS =
            "SELECT nextval('scm_db.mrp_result_seq') FROM generate_series(1, ?)";

    private static final String ALLOCATE_PEGGING_BLOCKS =
            "SELECT nextval('scm_db.mrp_pegging_seq') FROM generate_series(1, ?)";

    private static final String ALLOCATE_EXCEPTION_BLOCKS =
            "SELECT nextval('scm_db.mrp_exception_seq') FROM generate_series(1, ?)";

    private static final String INSERT_RESULT = """
            INSERT INTO scm_db.mrp_result (
                mrp_result_id, mrp_plan_id, item_id, item_code, item_type,
                low_level_code, require_date,
                gross_requirement, scrap_adjusted, on_hand, projected_on_hand,
                scheduled_receipt, safety_stock, net_requirement,
                lot_sizing_policy, lot_size, planned_order_qty,
                order_release_date, order_type, lead_time_days, risk_level,
                created_at, created_by, updated_at, updated_by
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                      now(), 'SYSTEM', now(), 'SYSTEM')
            """;

    private static final String INSERT_PEGGING = """
            INSERT INTO scm_db.mrp_pegging (
                pegging_id, mrp_result_id, source_type, source_id,
                parent_item_id, qty, path,
                created_at, created_by, updated_at, updated_by
            ) VALUES (?, ?, ?, ?, ?, ?, ?,
                      now(), 'SYSTEM', now(), 'SYSTEM')
            """;

    private static final String INSERT_EXCEPTION = """
            INSERT INTO scm_db.mrp_exception (
                exception_id, mrp_plan_id, item_id, severity,
                message_code, message, require_date,
                created_at, created_by, updated_at, updated_by
            ) VALUES (?, ?, ?, ?, ?, ?, ?,
                      now(), 'SYSTEM', now(), 'SYSTEM')
            """;

    private final JdbcTemplate jdbcTemplate;

    public MrpBulkInsert(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 결과 행을 쓴다. <b>엔티티에 ID를 채워 돌려준다</b> — Pegging이 그 값을 가리킨다.
     *
     * @param batchSize 한 번에 묶을 행 수. {@code madp.scm.mrp.batch.result-chunk}
     */
    public List<MrpResult> insertResults(List<MrpResult> results, int batchSize) {
        if (results.isEmpty()) {
            return results;
        }
        List<Long> ids = allocateIds(ALLOCATE_RESULT_BLOCKS, results.size());
        for (int i = 0; i < results.size(); i++) {
            results.get(i).assignId(ids.get(i));
        }

        batched(results, batchSize, INSERT_RESULT, (ps, row) -> {
            int i = 1;
            ps.setLong(i++, row.getId());
            ps.setLong(i++, row.getMrpPlanId());
            ps.setLong(i++, row.getItemId());
            ps.setString(i++, row.getItemCode());
            ps.setString(i++, row.getItemType());
            ps.setInt(i++, row.getLowLevelCode());
            ps.setObject(i++, row.getRequireDate());
            ps.setBigDecimal(i++, row.getGrossRequirement());
            ps.setBigDecimal(i++, row.getScrapAdjusted());
            ps.setBigDecimal(i++, row.getOnHand());
            ps.setBigDecimal(i++, row.getProjectedOnHand());
            ps.setBigDecimal(i++, row.getScheduledReceipt());
            ps.setBigDecimal(i++, row.getSafetyStock());
            ps.setBigDecimal(i++, row.getNetRequirement());
            ps.setString(i++, name(row.getLotSizingPolicy()));
            ps.setBigDecimal(i++, row.getLotSize());
            ps.setBigDecimal(i++, row.getPlannedOrderQty());
            ps.setObject(i++, row.getOrderReleaseDate());
            ps.setString(i++, name(row.getOrderType()));
            setNullableInt(ps, i++, row.getLeadTimeDays());
            ps.setString(i, name(row.getRiskLevel()));
        });

        log.debug("bulk inserted {} mrp_result rows", results.size());
        return results;
    }

    public List<MrpPegging> insertPegging(List<MrpPegging> links, int batchSize) {
        if (links.isEmpty()) {
            return links;
        }
        assignIds(links, ALLOCATE_PEGGING_BLOCKS, MrpPegging::assignId);

        batched(links, batchSize, INSERT_PEGGING, (ps, row) -> {
            int i = 1;
            ps.setLong(i++, row.getId());
            ps.setLong(i++, row.getMrpResultId());

            ps.setString(i++, SOURCE_TYPE.convertToDatabaseColumn(row.getSourceType()));
            ps.setLong(i++, row.getSourceId());
            setNullableLong(ps, i++, row.getParentItemId());
            ps.setBigDecimal(i++, row.getQty());
            ps.setString(i, row.getPath());
        });

        log.debug("bulk inserted {} mrp_pegging rows", links.size());
        return links;
    }

    public List<MrpException> insertExceptions(List<MrpException> exceptions, int batchSize) {
        if (exceptions.isEmpty()) {
            return exceptions;
        }
        assignIds(exceptions, ALLOCATE_EXCEPTION_BLOCKS, MrpException::assignId);

        batched(exceptions, batchSize, INSERT_EXCEPTION, (ps, row) -> {
            int i = 1;
            ps.setLong(i++, row.getId());
            ps.setLong(i++, row.getMrpPlanId());
            ps.setLong(i++, row.getItemId());
            ps.setString(i++, name(row.getSeverity()));
            ps.setString(i++, name(row.getMessageCode()));
            ps.setString(i++, row.getMessage());
            ps.setObject(i, row.getRequireDate());
        });

        log.debug("bulk inserted {} mrp_exception rows", exceptions.size());
        return exceptions;
    }

    /** 뽑은 ID를 행에 박는다. 세 테이블이 같은 절차를 쓴다. */
    private <T> void assignIds(List<T> rows, String allocateSql, IdAssigner<T> assigner) {
        List<Long> ids = allocateIds(allocateSql, rows.size());
        for (int i = 0; i < rows.size(); i++) {
            assigner.assign(rows.get(i), ids.get(i));
        }
    }

    @FunctionalInterface
    private interface IdAssigner<T> {
        void assign(T row, Long id);
    }

    /**
     * 시퀀스에서 ID를 블록 단위로 뽑는다.
     *
     * <h2>낱개로 뽑으면 안 되는 이유</h2>
     * 같은 시퀀스를 JPA가 {@code allocationSize=500}으로 쓴다. Hibernate의
     * {@code PooledOptimizer}는 {@code nextval}이 돌려준 값을 <b>블록의 끝</b>으로
     * 보고 {@code hi-499 .. hi}를 자기 것으로 쓴다.
     *
     * <p>여기서 {@code nextval}을 행마다 불러 그 값을 그대로 ID로 쓰면, 그 값은
     * JPA가 방금 받은 블록의 <b>마지막 번호</b>다. 두 경로가 같은 ID를 쓰게 된다.
     * 그래서 이쪽도 같은 규칙을 지킨다 — 받은 값은 블록의 끝이다.
     *
     * <p>{@code generate_series}로 필요한 블록 수만큼 한 쿼리에 받는다. 500행에
     * 왕복 한 번이라 낱개로 뽑을 때보다 오히려 싸다.
     *
     * <p>블록의 남는 번호는 버린다. {@code BIGINT} 범위에서 문제가 되지 않고,
     * ID를 촘촘하게 쓰는 것보다 두 경로가 겹치지 않는 쪽이 중요하다.
     */
    private List<Long> allocateIds(String allocateSql, int count) {
        int blocks = (count + ID_BLOCK - 1) / ID_BLOCK;
        List<Long> tops = jdbcTemplate.queryForList(allocateSql, Long.class, blocks);
        if (tops.size() != blocks) {
            throw new IllegalStateException("sequence returned " + tops.size()
                    + " blocks but " + blocks + " were requested");
        }

        List<Long> ids = new ArrayList<>(count);
        for (Long top : tops) {
            for (long id = top - ID_BLOCK + 1; id <= top && ids.size() < count; id++) {
                ids.add(id);
            }
        }
        return ids;
    }

    /**
     * 지정 크기로 나눠 {@code batchUpdate}를 부른다.
     *
     * <p><b>한 번에 전부 보내지 않는 이유</b> — 드라이버가 배치 전체를 메모리에 들고 있고,
     * 실패했을 때 어느 지점에서 깨졌는지 알기 어려워진다. 청크를 나누면 메모리가 일정하고
     * 실패 범위가 좁아진다.
     */
    private <T> void batched(List<T> rows, int batchSize, String sql, RowBinder<T> binder) {
        for (int start = 0; start < rows.size(); start += batchSize) {
            List<T> chunk = rows.subList(start, Math.min(start + batchSize, rows.size()));

            jdbcTemplate.batchUpdate(sql, new BatchPreparedStatementSetter() {
                @Override
                public void setValues(PreparedStatement ps, int index) throws SQLException {
                    binder.bind(ps, chunk.get(index));
                }

                @Override
                public int getBatchSize() {
                    return chunk.size();
                }
            });
        }
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }

    private static void setNullableInt(PreparedStatement ps, int index, Integer value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.INTEGER);
        } else {
            ps.setInt(index, value);
        }
    }

    private static void setNullableLong(PreparedStatement ps, int index, Long value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.BIGINT);
        } else {
            ps.setLong(index, value);
        }
    }

    @FunctionalInterface
    private interface RowBinder<T> {
        void bind(PreparedStatement ps, T row) throws SQLException;
    }
}
