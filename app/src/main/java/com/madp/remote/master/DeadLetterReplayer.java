package com.madp.remote.master;

import com.madp.common.jpa.inbox.EventConsumerGuard.Outcome;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.support.KafkaHeaders;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * DLT를 읽고, 다시 반영하고, 버린다.
 *
 * <h2>어디까지 했는지는 Kafka에 둔다</h2>
 * 그룹 {@code <원래 그룹>.dlt-replay}의 커밋 오프셋이 "여기까지 처리했다"이고 그 뒤가
 * 남은 것이다. 표를 따로 두지 않는다. DLT의 레코드는 지우지 않는다 — 무엇이 실패했었는지
 * 나중에도 볼 수 있다.
 *
 * <h2>원래 토픽에 다시 보내지 않는다</h2>
 * master 토픽은 세 그룹이 함께 읽는다. 다시 보내면 실패하지 않은 그룹도 또 받는다.
 * 실패한 그룹의 반영 코드를 직접 부른다 — 리스너가 부르는 것과 같은 코드다
 * ({@link MasterConsumerGroups}). 중복·순서 역전은 여기서도 {@code processed_event}와
 * 버전 비교가 막으므로, 이미 더 새 스냅샷이 반영된 뒤라면 STALE로 끝난다.
 *
 * <h2>첫 실패에서 멈춘다</h2>
 * 처리 위치가 파티션마다 오프셋 하나라서 가운데를 건너뛸 수 없다. 원인을 고치지 못한
 * 레코드는 {@link #discard}로 <b>사람이 명시적으로</b> 넘긴다.
 *
 * <p>한 프로세스 안에서는 메서드를 직렬화한다. 인스턴스가 여럿이면 같은 그룹을 동시에
 * 재처리하지 않도록 운영자가 한 곳에서만 부른다 — 파티션을 직접 배정하므로 그룹 조정이
 * 막아 주지 않는다.
 */
public class DeadLetterReplayer {

    private static final Logger log = LoggerFactory.getLogger(DeadLetterReplayer.class);

    private static final int PREVIEW_CHARS = 300;

    /** 레코드 값(봉투 JSON) 하나를 그 그룹의 Read-Model에 반영한다. */
    @FunctionalInterface
    public interface Projection {
        Outcome project(String group, String json);
    }

    public record DeadLetter(int partition, long offset, String key, String originalTopic,
                             Long originalOffset, String exception, String cause, String message,
                             Instant failedAt, String valuePreview) {
    }

    public record Pending(String group, String topic, long count, List<DeadLetter> head) {
    }

    /**
     * @param failedAt 멈춘 레코드. 전부 처리했으면 null
     */
    public record ReplayResult(String group, int applied, int duplicate, int stale, int ignored,
                               long remaining, DeadLetter failedAt, String error) {
    }

    private final Function<String, Consumer<String, String>> consumers;
    private final Projection projection;
    private final Duration timeout;

    /**
     * @param consumers 그룹 ID를 받아 소비자를 만든다. 자동 커밋은 꺼져 있어야 한다
     * @param timeout   한 번의 조회·재처리가 DLT를 읽는 데 쓸 수 있는 시간
     */
    public DeadLetterReplayer(Function<String, Consumer<String, String>> consumers,
                              Projection projection, Duration timeout) {
        this.consumers = consumers;
        this.projection = projection;
        this.timeout = timeout;
    }

    /** 남은 건수와 앞에서 {@code limit}건. */
    public synchronized Pending pending(String group, int limit) {
        try (Cursor cursor = open(group)) {
            List<DeadLetter> head = new ArrayList<>();
            if (limit > 0) {
                cursor.read(record -> {
                    head.add(describe(record));
                    return head.size() < limit;
                });
            }
            return new Pending(group, cursor.topic, cursor.initialRemaining, head);
        }
    }

    public synchronized ReplayResult replay(String group) {
        try (Cursor cursor = open(group)) {
            int[] counts = new int[4];
            DeadLetter[] failed = {null};
            String[] error = {null};

            cursor.read(record -> {
                Outcome outcome;
                try {
                    outcome = projection.project(group, record.value());
                } catch (RuntimeException e) {
                    failed[0] = describe(record);
                    error[0] = e.toString();
                    log.warn("dead letter replay stopped: group={}, partition={}, offset={}: {}",
                            group, record.partition(), record.offset(), e.toString());
                    return false;
                }
                cursor.commit(record);
                counts[outcome == null ? 3 : switch (outcome) {
                    case APPLIED -> 0;
                    case DUPLICATE -> 1;
                    case STALE -> 2;
                }]++;
                return true;
            });

            int done = counts[0] + counts[1] + counts[2] + counts[3];
            log.info("dead letter replay: group={}, replayed={}, applied={}, duplicate={}, stale={}, "
                            + "ignored={}", group, done, counts[0], counts[1], counts[2], counts[3]);
            return new ReplayResult(group, counts[0], counts[1], counts[2], counts[3],
                    cursor.initialRemaining - done, failed[0], error[0]);
        }
    }

    /**
     * 맨 앞 레코드를 반영하지 않고 넘긴다. 잘못 누르지 않도록 파티션과 오프셋을 받아 지금
     * 맨 앞인지 확인한다.
     */
    public synchronized DeadLetter discard(String group, int partition, long offset) {
        try (Cursor cursor = open(group)) {
            TopicPartition tp = new TopicPartition(cursor.topic, partition);
            Long position = cursor.start.get(tp);
            if (position == null || position != offset || offset >= cursor.end.get(tp)) {
                throw new BusinessException(ErrorCode.ERR_SYS_001,
                        "맨 앞의 레코드만 버릴 수 있습니다")
                        .with("partition", partition)
                        .with("head", position);
            }
            DeadLetter[] discarded = {null};
            cursor.read(record -> {
                if (record.partition() != partition) {
                    return true;
                }
                discarded[0] = describe(record);
                cursor.commit(record);
                return false;
            });
            log.warn("dead letter discarded: group={}, partition={}, offset={}, key={}",
                    group, partition, offset, discarded[0] == null ? null : discarded[0].key());
            return discarded[0];
        }
    }

    private Cursor open(String group) {
        Consumer<String, String> consumer = consumers.apply(DeadLetters.replayGroupOf(group));
        try {
            return new Cursor(consumer, DeadLetters.topicOf(group), timeout);
        } catch (RuntimeException e) {
            consumer.close();
            throw e;
        }
    }

    /** 커밋된 위치부터, 연 순간의 끝까지. 그 사이에 새로 들어온 것은 다음 호출이 본다. */
    private static final class Cursor implements AutoCloseable {

        private final Consumer<String, String> consumer;
        private final String topic;
        private final Duration timeout;
        private final Map<TopicPartition, Long> start = new java.util.HashMap<>();
        private final Map<TopicPartition, Long> end;
        private final long initialRemaining;

        Cursor(Consumer<String, String> consumer, String topic, Duration timeout) {
            this.consumer = consumer;
            this.topic = topic;
            this.timeout = timeout;

            List<PartitionInfo> partitions = consumer.partitionsFor(topic);
            List<TopicPartition> tps = partitions == null ? List.of() : partitions.stream()
                    .map(p -> new TopicPartition(topic, p.partition()))
                    .toList();
            consumer.assign(tps);

            Map<TopicPartition, OffsetAndMetadata> committed = consumer.committed(new HashSet<>(tps));
            Map<TopicPartition, Long> beginning = consumer.beginningOffsets(tps);
            this.end = consumer.endOffsets(tps);

            long remaining = 0;
            for (TopicPartition tp : tps) {
                OffsetAndMetadata mark = committed.get(tp);
                long first = beginning.getOrDefault(tp, 0L);
                // 보존 기간이 지나 앞이 잘렸으면 남아 있는 맨 앞부터
                long from = mark == null ? first : Math.max(mark.offset(), first);
                consumer.seek(tp, from);
                start.put(tp, from);
                remaining += Math.max(0, end.getOrDefault(tp, from) - from);
            }
            this.initialRemaining = remaining;
        }

        /** 끝까지 읽거나 {@code visitor}가 false를 돌려줄 때까지. */
        void read(Predicate<ConsumerRecord<String, String>> visitor) {
            long deadline = System.nanoTime() + timeout.toNanos();
            while (!caughtUp()) {
                if (System.nanoTime() > deadline) {
                    throw new IllegalStateException("timed out reading " + topic);
                }
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(200))) {
                    TopicPartition tp = new TopicPartition(record.topic(), record.partition());
                    if (record.offset() >= end.get(tp)) {
                        continue;
                    }
                    if (!visitor.test(record)) {
                        return;
                    }
                }
            }
        }

        void commit(ConsumerRecord<String, String> record) {
            consumer.commitSync(Map.of(new TopicPartition(record.topic(), record.partition()),
                    new OffsetAndMetadata(record.offset() + 1)));
        }

        private boolean caughtUp() {
            for (Map.Entry<TopicPartition, Long> e : end.entrySet()) {
                if (consumer.position(e.getKey()) < e.getValue()) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public void close() {
            consumer.close();
        }
    }

    static DeadLetter describe(ConsumerRecord<String, String> record) {
        String value = record.value();
        return new DeadLetter(
                record.partition(),
                record.offset(),
                record.key(),
                text(record, KafkaHeaders.DLT_ORIGINAL_TOPIC),
                number(record, KafkaHeaders.DLT_ORIGINAL_OFFSET),
                text(record, KafkaHeaders.DLT_EXCEPTION_FQCN),
                text(record, KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN),
                text(record, KafkaHeaders.DLT_EXCEPTION_MESSAGE),
                Instant.ofEpochMilli(record.timestamp()),
                value == null || value.length() <= PREVIEW_CHARS
                        ? value : value.substring(0, PREVIEW_CHARS) + "…");
    }

    private static String text(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    /** spring-kafka는 원래 오프셋을 8바이트 big-endian으로 싣는다. */
    private static Long number(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null || header.value().length != Long.BYTES
                ? null : ByteBuffer.wrap(header.value()).getLong();
    }
}
