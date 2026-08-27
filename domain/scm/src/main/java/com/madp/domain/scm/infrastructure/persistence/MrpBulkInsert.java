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
 * <p>Pegging과 예외는 아무도 ID를 읽지 않으므로 SQL 안에서 {@code nextval}을 부른다 —
 * 왕복이 아예 없다.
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

    private static final String ALLOCATE_RESULT_IDS =
            "SELECT nextval('scm_db.mrp_result_seq') FROM generate_series(1, ?)";

    private static final String INSERT_RESULT = """
            INSERT INTO scm_db.mrp_result (
                mrp_result_id, mrp_plan_id, item_id, item_code, item_type,
                low_level_code, require_date,
                gross_requirement, scrap_adjusted, on_hand, scheduled_receipt,
                safety_stock, net_requirement,
                lot_sizing_policy, lot_size, planned_order_qty,
                order_release_date, order_type, lead_time_days, risk_level,
                created_at, created_by, updated_at, updated_by
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                      now(), 'SYSTEM', now(), 'SYSTEM')
            """;

    private static final String INSERT_PEGGING = """
            INSERT INTO scm_db.mrp_pegging (
                pegging_id, mrp_result_id, source_type, source_id,
                parent_item_id, qty, path,
                created_at, created_by, updated_at, updated_by
            ) VALUES (nextval('scm_db.mrp_pegging_seq'), ?, ?, ?, ?, ?, ?,
                      now(), 'SYSTEM', now(), 'SYSTEM')
            """;

    private static final String INSERT_EXCEPTION = """
            INSERT INTO scm_db.mrp_exception (
                exception_id, mrp_plan_id, item_id, severity,
                message_code, message, require_date,
                created_at, created_by, updated_at, updated_by
            ) VALUES (nextval('scm_db.mrp_exception_seq'), ?, ?, ?, ?, ?, ?,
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
        List<Long> ids = allocateIds(results.size());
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
        batched(links, batchSize, INSERT_PEGGING, (ps, row) -> {
            int i = 1;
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
        batched(exceptions, batchSize, INSERT_EXCEPTION, (ps, row) -> {
            int i = 1;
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

    /**
     * 시퀀스에서 ID를 한 번에 뽑는다.
     *
     * <p>{@code generate_series}로 한 쿼리에 끝낸다. {@code nextval}을 행마다 부르면
     * 50만 번 왕복이고, 그러면 배치 insert로 아낀 것을 시퀀스 호출로 다시 잃는다.
     */
    private List<Long> allocateIds(int count) {
        List<Long> ids = jdbcTemplate.queryForList(ALLOCATE_RESULT_IDS, Long.class, count);
        if (ids.size() != count) {
            throw new IllegalStateException(
                    "sequence returned " + ids.size() + " ids but " + count + " were requested");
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
