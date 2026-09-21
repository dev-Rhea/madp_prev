package com.madp.remote.master;

import com.madp.common.jpa.inbox.EventConsumerGuard.Outcome;
import com.madp.common.web.error.BusinessException;
import com.madp.remote.master.DeadLetterReplayer.DeadLetter;
import com.madp.remote.master.DeadLetterReplayer.Pending;
import com.madp.remote.master.DeadLetterReplayer.ReplayResult;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.KafkaHeaders;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * DLT 재처리. 커밋 오프셋이 "여기까지 했다"이므로, 소비자를 호출마다 새로 만들어도 커밋은
 * 이어져야 한다 — 테스트에서는 커밋을 공유 저장소에 모았다가 새 MockConsumer에 넣어 준다.
 */
@DisplayName("DLT 재처리 — 남은 것 · 다시 반영 · 버리기")
class DeadLetterReplayerTest {

    private static final String GROUP = "madp-demand";
    private static final String DLT = "madp-demand.dlt";
    private static final TopicPartition TP = new TopicPartition(DLT, 0);

    private final List<ConsumerRecord<String, String>> log = new ArrayList<>();
    private final Map<String, Map<TopicPartition, OffsetAndMetadata>> commits = new HashMap<>();
    private final Map<String, Outcome> outcomes = new HashMap<>();
    private final List<String> projected = new ArrayList<>();

    private DeadLetterReplayer replayer;

    @BeforeEach
    void setUp() {
        replayer = new DeadLetterReplayer(this::consumer, (group, json) -> {
            projected.add(group + ":" + json);
            if (json.startsWith("broken")) {
                throw new IllegalStateException("cannot project " + json);
            }
            return outcomes.getOrDefault(json, Outcome.APPLIED);
        }, Duration.ofSeconds(5));
    }

    /** 브로커 한 대를 흉내 낸다 — 같은 로그, 그룹별 커밋. */
    private MockConsumer<String, String> consumer(String groupId) {
        Map<TopicPartition, OffsetAndMetadata> committed =
                commits.computeIfAbsent(groupId, g -> new HashMap<>());
        MockConsumer<String, String> consumer = new MockConsumer<>("earliest") {
            @Override
            public synchronized void commitSync(Map<TopicPartition, OffsetAndMetadata> offsets) {
                super.commitSync(offsets);
                committed.putAll(offsets);
            }

            @Override
            public synchronized Map<TopicPartition, OffsetAndMetadata> committed(
                    Set<TopicPartition> partitions) {
                Map<TopicPartition, OffsetAndMetadata> result = new HashMap<>();
                partitions.forEach(tp -> result.put(tp, committed.get(tp)));
                return result;
            }
        };
        consumer.updatePartitions(DLT, List.of(new PartitionInfo(DLT, 0, null, null, null)));
        consumer.updateBeginningOffsets(Map.of(TP, 0L));
        consumer.updateEndOffsets(Map.of(TP, (long) log.size()));
        consumer.schedulePollTask(() -> log.forEach(consumer::addRecord));
        return consumer;
    }

    private void deadLetter(String value, long originalOffset) {
        RecordHeaders headers = new RecordHeaders();
        headers.add(KafkaHeaders.DLT_ORIGINAL_TOPIC,
                "master.item.snapshot".getBytes(StandardCharsets.UTF_8));
        headers.add(KafkaHeaders.DLT_ORIGINAL_OFFSET,
                ByteBuffer.allocate(Long.BYTES).putLong(originalOffset).array());
        headers.add(KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN,
                "org.springframework.jdbc.BadSqlGrammarException".getBytes(StandardCharsets.UTF_8));
        log.add(new ConsumerRecord<>(DLT, 0, log.size(), 1_700_000_000_000L,
                TimestampType.CREATE_TIME, -1, -1, "item:" + log.size(), value, headers,
                Optional.empty()));
    }

    @Test
    @DisplayName("남은 것은 원래 위치와 원인을 함께 보여 주고, 아무것도 커밋하지 않는다")
    void pendingDescribesWithoutCommitting() {
        deadLetter("a", 41);
        deadLetter("b", 42);

        Pending pending = replayer.pending(GROUP, 20);

        assertThat(pending.count()).isEqualTo(2);
        assertThat(pending.head()).extracting(DeadLetter::originalOffset).containsExactly(41L, 42L);
        assertThat(pending.head().getFirst().originalTopic()).isEqualTo("master.item.snapshot");
        assertThat(pending.head().getFirst().cause()).endsWith("BadSqlGrammarException");
        assertThat(projected).isEmpty();
        assertThat(replayer.pending(GROUP, 20).count()).as("조회는 위치를 옮기지 않는다").isEqualTo(2);
    }

    @Test
    @DisplayName("★ 다시 반영한 만큼 위치가 옮겨 가고, 다음 호출은 그 뒤만 본다")
    void replayAdvances() {
        deadLetter("a", 1);
        deadLetter("b", 2);
        outcomes.put("b", Outcome.STALE);

        ReplayResult result = replayer.replay(GROUP);

        assertThat(result.applied()).isEqualTo(1);
        assertThat(result.stale()).as("그사이 더 새 스냅샷이 반영됐으면 낡은 것으로 끝난다")
                .isEqualTo(1);
        assertThat(result.remaining()).isZero();
        assertThat(result.failedAt()).isNull();
        assertThat(projected).containsExactly("madp-demand:a", "madp-demand:b");
        assertThat(commits.get("madp-demand.dlt-replay").get(TP).offset()).isEqualTo(2);

        deadLetter("c", 3);
        replayer.replay(GROUP);
        assertThat(projected).as("이미 한 것은 다시 하지 않는다").last().isEqualTo("madp-demand:c");
        assertThat(projected).hasSize(3);
    }

    @Test
    @DisplayName("★ 첫 실패에서 멈추고 그 레코드가 맨 앞에 남는다")
    void replayStopsAtFirstFailure() {
        deadLetter("a", 1);
        deadLetter("broken-b", 2);
        deadLetter("c", 3);

        ReplayResult result = replayer.replay(GROUP);

        assertThat(result.applied()).isEqualTo(1);
        assertThat(result.remaining()).isEqualTo(2);
        assertThat(result.failedAt().offset()).isEqualTo(1);
        assertThat(result.error()).contains("cannot project broken-b");
        assertThat(projected).as("실패 뒤의 것은 건드리지 않는다")
                .containsExactly("madp-demand:a", "madp-demand:broken-b");
        assertThat(replayer.pending(GROUP, 1).head().getFirst().valuePreview()).isEqualTo("broken-b");
    }

    @Test
    @DisplayName("버리기는 맨 앞 레코드만 — 그 뒤 재처리가 이어진다")
    void discardOnlyTheHead() {
        deadLetter("broken-a", 1);
        deadLetter("b", 2);

        assertThatThrownBy(() -> replayer.discard(GROUP, 0, 1))
                .as("맨 앞이 아닌 것을 버리면 사이의 레코드가 함께 사라진다")
                .isInstanceOf(BusinessException.class);

        DeadLetter discarded = replayer.discard(GROUP, 0, 0);
        assertThat(discarded.valuePreview()).isEqualTo("broken-a");
        assertThat(projected).as("버린 것은 반영하지 않는다").isEmpty();

        ReplayResult result = replayer.replay(GROUP);
        assertThat(result.applied()).isEqualTo(1);
        assertThat(projected).containsExactly("madp-demand:b");
    }

    @Test
    @DisplayName("DLT가 아직 없으면 남은 것도 없다")
    void missingTopicIsEmpty() {
        DeadLetterReplayer noTopic = new DeadLetterReplayer(
                group -> new MockConsumer<>("earliest"), (g, json) -> null, Duration.ofSeconds(1));

        assertThat(noTopic.pending(GROUP, 20).count()).isZero();
        assertThat(noTopic.replay(GROUP).remaining()).isZero();
    }
}
