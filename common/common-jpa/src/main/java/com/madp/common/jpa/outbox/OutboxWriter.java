package com.madp.common.jpa.outbox;

import com.madp.common.event.DomainEvent;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Transactional Outbox 기록기. 스키마 하나에 하나씩 둔다.
 *
 * <h2>같은 트랜잭션이 전부다</h2>
 * 도메인 상태를 바꾸는 트랜잭션 안에서 이벤트를 {@code outbox_event}에 쓴다. 둘이 한
 * 커밋으로 묶이므로 "상태는 바뀌었는데 이벤트가 없다"와 "이벤트는 나갔는데 상태는
 * 롤백됐다"가 둘 다 불가능해진다. 브로커에 직접 보내면 둘 중 하나가 반드시 생긴다.
 *
 * <p>그래서 {@link Propagation#MANDATORY}다. 트랜잭션 밖에서 부르면 기록 자체가 거부된다 —
 * 혼자 커밋되는 아웃박스 행은 이 패턴이 막으려던 바로 그 상태다.
 *
 * <p>JPA 트랜잭션 안에서 {@link JdbcTemplate}으로 쓴다. {@code JpaTransactionManager}가
 * 같은 커넥션을 JDBC에도 묶어 두므로 엔티티 변경과 한 트랜잭션이다.
 *
 * <h2>발행은 아직 없다</h2>
 * 이 슬라이스는 기록까지다. {@code published_at}은 비어 있고, 모놀리식 안의 전달은 기존
 * {@code AFTER_COMMIT} 리스너가 계속 맡는다. 릴레이(아웃박스 → Kafka)가 붙으면 그때 리스너를
 * 걷어낸다 — 먼저 걷어내면 그 사이에 이벤트가 아무 데도 가지 않는다.
 */
@Transactional(propagation = Propagation.MANDATORY)
public class OutboxWriter {

    /** {@code TraceIdFilter.MDC_KEY}와 같아야 한다. common-web에 의존하지 않으려고 값을 둔다. */
    static final String TRACE_ID_MDC_KEY = "traceId";

    /** 테이블 이름을 문자열로 잇기 때문에 스키마 이름을 제한한다. */
    private static final Pattern SCHEMA = Pattern.compile("[a-z][a-z_]*");

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final String insertSql;

    public OutboxWriter(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper, String schema) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        if (schema == null || !SCHEMA.matcher(schema).matches()) {
            throw new IllegalArgumentException("invalid schema name: " + schema);
        }
        this.insertSql = """
                INSERT INTO %s.outbox_event (
                    event_id, event_type, topic, partition_key,
                    aggregate_type, aggregate_id, version,
                    payload, trace_id, occurred_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?)
                """.formatted(schema);
    }

    /**
     * 이벤트를 기록한다. 호출하는 트랜잭션과 함께 커밋되거나 함께 롤백된다.
     *
     * @return 기록한 행. {@code eventId}는 여기서 정해진다
     */
    public OutboxRecord append(DomainEvent event) {
        OutboxRecord record = OutboxRecord.of(event, objectMapper.writeValueAsString(event),
                MDC.get(TRACE_ID_MDC_KEY), UUID.randomUUID());

        jdbcTemplate.update(insertSql,
                record.eventId(),
                record.eventType(),
                record.topic(),
                record.partitionKey(),
                record.aggregateType(),
                record.aggregateId(),
                record.version(),
                record.payload(),
                record.traceId(),
                Timestamp.from(record.occurredAt()));
        return record;
    }
}
