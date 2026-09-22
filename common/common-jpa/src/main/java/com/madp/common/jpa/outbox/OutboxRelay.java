package com.madp.common.jpa.outbox;

import com.madp.common.jpa.inbox.EventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 아웃박스 릴레이 — 미발행 행을 읽어 내보내고 {@code published_at}을 채운다.
 *
 * <p>무엇으로 내보내는지는 모른다. {@link Sender}가 Kafka든 다른 무엇이든, 이 클래스가
 * 지키는 것은 순서와 "최소 한 번"뿐이다.
 *
 * <h2>최소 한 번</h2>
 * 보낸 뒤에 표시한다. 보내고 표시하기 전에 죽으면 다음 회차에 같은 행을 또 보낸다 —
 * 소비자의 {@code processed_event}가 그것을 걸러낸다(MSA ②). 반대 순서(표시 후 전송)는
 * 죽는 순간 이벤트가 영영 나가지 않는다.
 *
 * <h2>순서</h2>
 * {@code outbox_id} 순으로 보낸다. 한 묶음 안에서 하나라도 실패하면 <b>거기서 멈춘다</b> —
 * 뒤의 행을 먼저 보내면 같은 애그리거트의 이벤트가 뒤집혀 나간다. 실패한 행은
 * {@code retry_count}를 올리고 다음 회차에 다시 시도한다.
 *
 * <h2>한 번에 한 묶음 — advisory lock</h2>
 * 인스턴스가 여럿이면 릴레이도 여럿이다. 묶음마다 트랜잭션 수준 advisory lock
 * ({@code pg_try_advisory_xact_lock})을 먼저 잡고, 못 잡으면 기다리지 않고 0을 돌려준다 —
 * 다른 릴레이가 보내는 중이고, 남은 것은 다음 회차가 이어받는다. 잠금은 커밋과 함께 풀리므로
 * 다음 묶음은 앞 묶음이 발행 표시까지 끝난 뒤에만 시작된다.
 *
 * <p>전에는 {@code FOR UPDATE SKIP LOCKED}에 맡겼다. 같은 행을 두 번 집지는 않지만, 뒤 릴레이가
 * 앞 릴레이가 잡은 행을 <b>건너뛰고 그 뒤를 먼저 보낸다</b> — 같은 품목의 스냅샷 순서가
 * 뒤집힌다({@code OutboxRelayConcurrencyTest}가 재현했다). 행 잠금은 이제 {@code FOR UPDATE}로
 * 건너뛰지 않는다. 다른 무엇이 행을 잡고 있으면 기다린다 — 건너뛰는 순간 순서가 깨진다.
 *
 * <p>잠금 키는 스키마마다 다르다({@code hashtext('madp.outbox_relay.<schema>')}). 서비스마다
 * 아웃박스가 따로면 서로를 막지 않는다.
 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private static final Pattern SCHEMA = Pattern.compile("[a-z][a-z_]*");

    /** 봉투 하나를 내보낸다. 돌아오면 성공이고, 실패는 예외로 알린다. */
    @FunctionalInterface
    public interface Sender {
        void send(EventEnvelope envelope, String partitionKey) throws Exception;
    }

    private record Row(long outboxId, String partitionKey, EventEnvelope envelope) {
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final Sender sender;
    private final int batchSize;
    private final String selectSql;
    private final String markSql;
    private final String failSql;
    private final String lockKey;

    private static final String TRY_LOCK_SQL = "SELECT pg_try_advisory_xact_lock(hashtext(?))";

    public OutboxRelay(JdbcTemplate jdbc, TransactionTemplate transaction, String schema,
                       Sender sender, int batchSize) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.transaction = Objects.requireNonNull(transaction, "transaction must not be null");
        this.sender = Objects.requireNonNull(sender, "sender must not be null");
        if (schema == null || !SCHEMA.matcher(schema).matches()) {
            throw new IllegalArgumentException("invalid schema name: " + schema);
        }
        if (batchSize < 1) {
            throw new IllegalArgumentException("batchSize must be positive: " + batchSize);
        }
        this.batchSize = batchSize;
        this.selectSql = """
                SELECT outbox_id, event_id, event_type, topic, partition_key, aggregate_type,
                       aggregate_id, version, payload::text AS payload, trace_id, occurred_at
                FROM %s.outbox_event
                WHERE published_at IS NULL
                ORDER BY outbox_id
                LIMIT ?
                FOR UPDATE
                """.formatted(schema);
        this.markSql = "UPDATE %s.outbox_event SET published_at = now() WHERE outbox_id = ?"
                .formatted(schema);
        this.failSql = "UPDATE %s.outbox_event SET retry_count = retry_count + 1 WHERE outbox_id = ?"
                .formatted(schema);
        this.lockKey = "madp.outbox_relay." + schema;
    }

    private static final RowMapper<Row> ROW = (rs, n) -> new Row(
            rs.getLong("outbox_id"),
            rs.getString("partition_key"),
            new EventEnvelope(
                    rs.getObject("event_id", UUID.class),
                    rs.getString("event_type"),
                    rs.getString("topic"),
                    rs.getString("aggregate_type"),
                    rs.getLong("aggregate_id"),
                    rs.getObject("version", Long.class),
                    rs.getString("payload"),
                    rs.getString("trace_id"),
                    rs.getTimestamp("occurred_at").toInstant()));

    /**
     * 한 묶음을 내보낸다.
     *
     * @return 발행 표시한 행 수. 0이면 밀린 것이 없거나, 첫 행부터 실패했거나, 다른 릴레이가
     *         보내는 중이다
     */
    public int relayOnce() {
        Integer relayed = transaction.execute(status -> {
            if (!Boolean.TRUE.equals(jdbc.queryForObject(TRY_LOCK_SQL, Boolean.class, lockKey))) {
                log.debug("another relay is draining {}; leaving it to the next round", lockKey);
                return 0;
            }
            List<Row> rows = jdbc.query(selectSql, ROW, batchSize);
            int sent = 0;
            for (Row row : rows) {
                try {
                    sender.send(row.envelope(), row.partitionKey());
                } catch (Exception e) {
                    jdbc.update(failSql, row.outboxId());
                    log.warn("outbox relay stopped at outbox_id={} ({} {}:{}): {}",
                            row.outboxId(), row.envelope().eventType(),
                            row.envelope().aggregateType(), row.envelope().aggregateId(),
                            e.toString());
                    break;
                }
                jdbc.update(markSql, row.outboxId());
                sent++;
            }
            return sent;
        });
        return relayed == null ? 0 : relayed;
    }

    /** 밀린 것이 없을 때까지 묶음을 반복한다. 실패하면 멈추고 다음 호출에 맡긴다. */
    public int drain() {
        int total = 0;
        while (true) {
            int relayed = relayOnce();
            total += relayed;
            if (relayed < batchSize) {
                return total;
            }
        }
    }
}
