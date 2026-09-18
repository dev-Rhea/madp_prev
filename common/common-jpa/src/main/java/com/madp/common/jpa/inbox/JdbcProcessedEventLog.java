package com.madp.common.jpa.inbox;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * {@code {schema}.processed_event}에 기록한다.
 *
 * <p><b>{@code ON CONFLICT DO NOTHING}으로 판정한다.</b> 먼저 조회하고 없으면 넣는 방식은
 * 같은 이벤트가 동시에 두 번 오면 둘 다 "없음"을 보고 둘 다 반영한다. PK 충돌은 DB가
 * 한쪽만 통과시키고, 예외 대신 0행으로 알려 주므로 트랜잭션도 깨지지 않는다 — 제약 위반
 * 예외로 받으면 PostgreSQL에서는 그 트랜잭션 전체가 중단 상태가 된다.
 */
class JdbcProcessedEventLog implements ProcessedEventLog {

    /** 테이블 이름을 문자열로 잇기 때문에 스키마 이름을 제한한다. */
    private static final Pattern SCHEMA = Pattern.compile("[a-z][a-z_]*");

    private final JdbcTemplate jdbcTemplate;
    private final String insertSql;

    JdbcProcessedEventLog(JdbcTemplate jdbcTemplate, String schema) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
        if (schema == null || !SCHEMA.matcher(schema).matches()) {
            throw new IllegalArgumentException("invalid schema name: " + schema);
        }
        this.insertSql = """
                INSERT INTO %s.processed_event (event_id, topic, aggregate_type, aggregate_id)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (event_id) DO NOTHING
                """.formatted(schema);
    }

    @Override
    public boolean markProcessed(EventEnvelope envelope) {
        int inserted = jdbcTemplate.update(insertSql,
                envelope.eventId(),
                envelope.topic(),
                envelope.aggregateType(),
                envelope.aggregateId());
        return inserted == 1;
    }
}
