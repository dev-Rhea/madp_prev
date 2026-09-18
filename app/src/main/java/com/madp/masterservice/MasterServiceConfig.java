package com.madp.masterservice;

import com.madp.common.jpa.outbox.OutboxRelay;
import com.madp.domain.master.domain.entity.Plant;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.ZoneId;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * master 서비스의 인프라 — 시계, Kafka producer, 아웃박스 릴레이.
 *
 * <h2>Kafka 자동 설정을 쓰지 않는다</h2>
 * Boot 4는 Kafka 자동 설정을 별도 모듈로 분리했고 그 모듈이 이 환경에 없다. 필요한 것은
 * producer 하나라 직접 만든다. 값은 문자열로 보낸다 — 봉투 JSON은 앱의 Jackson 3
 * {@code ObjectMapper}로 만든다. spring-kafka의 JSON 직렬화기는 Jackson 2 기반이라
 * 날짜·레코드 표현이 앱의 나머지와 갈라질 수 있다.
 *
 * <h2>{@code acks=all} · 멱등 producer</h2>
 * 릴레이는 전송이 확인된 뒤에만 {@code published_at}을 채운다. 리더만 받고 죽으면 유실이므로
 * 복제까지 기다린다. 재시도로 같은 레코드가 두 번 들어가는 것은 멱등 producer가 막고,
 * 그래도 새는 중복은 소비자의 {@code processed_event}가 막는다.
 */
@Configuration
public class MasterServiceConfig {

    private static final Logger log = LoggerFactory.getLogger(MasterServiceConfig.class);

    /** master가 내보내는 토픽. 소비자가 구독을 시작하기 전에 있어야 해서 미리 만든다. */
    static final String[] TOPICS = {
            "master.item.snapshot",
            "master.bom.snapshot",
            "master.calendar.snapshot",
            "master.line.snapshot",
            "master.bom.changed"};

    @Bean
    public Clock clock() {
        return Clock.system(ZoneId.of(Plant.DEFAULT_TIMEZONE));
    }

    @Bean
    public ProducerFactory<String, String> producerFactory(
            @Value("${madp.kafka.bootstrap-servers}") String bootstrapServers) {
        return new DefaultKafkaProducerFactory<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.ACKS_CONFIG, "all",
                ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true,
                ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 30_000,
                ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 10_000));
    }

    @Bean
    public KafkaTemplate<String, String> kafkaTemplate(ProducerFactory<String, String> factory) {
        return new KafkaTemplate<>(factory);
    }

    @Bean
    public KafkaAdmin kafkaAdmin(@Value("${madp.kafka.bootstrap-servers}") String bootstrapServers) {
        return new KafkaAdmin(Map.of("bootstrap.servers", bootstrapServers));
    }

    /**
     * 파티션 키가 애그리거트({@code item:1001})라 같은 품목의 이벤트는 한 파티션에서 순서대로
     * 나간다. 파티션 수는 소비자 병렬도의 상한이다.
     */
    @Bean
    public KafkaAdmin.NewTopics masterTopics(
            @Value("${madp.kafka.partitions:3}") int partitions,
            @Value("${madp.kafka.replication-factor:1}") short replicationFactor) {
        NewTopic[] topics = new NewTopic[TOPICS.length];
        for (int i = 0; i < TOPICS.length; i++) {
            topics[i] = new NewTopic(TOPICS[i], partitions, replicationFactor);
        }
        return new KafkaAdmin.NewTopics(topics);
    }

    /**
     * 동기 전송이다 — {@code get}으로 확인을 기다린다. 확인 없이 표시하면 "최소 한 번"이
     * 깨진다. 처리량은 묶음 단위로 확보한다.
     */
    @Bean
    public OutboxRelay masterOutboxRelay(JdbcTemplate jdbc,
                                         PlatformTransactionManager transactionManager,
                                         KafkaTemplate<String, String> kafka,
                                         ObjectMapper objectMapper,
                                         @Value("${madp.outbox.relay.batch-size:500}") int batchSize) {
        return new OutboxRelay(jdbc, new TransactionTemplate(transactionManager), "master_db",
                (envelope, key) -> kafka.send(envelope.topic(), key,
                                objectMapper.writeValueAsString(envelope))
                        .get(10, TimeUnit.SECONDS),
                batchSize);
    }

    /** 폴링 릴레이. 끝나야 다음이 시작한다 — 두 회차가 겹치지 않는다. */
    @Bean
    public RelayScheduler relayScheduler(OutboxRelay masterOutboxRelay) {
        return new RelayScheduler(masterOutboxRelay);
    }

    public static class RelayScheduler {

        private final OutboxRelay relay;

        RelayScheduler(OutboxRelay relay) {
            this.relay = relay;
        }

        @Scheduled(fixedDelayString = "${madp.outbox.relay.interval-ms:500}")
        public void relay() {
            int relayed = relay.drain();
            if (relayed > 0) {
                log.debug("relayed {} outbox rows to kafka", relayed);
            }
        }
    }
}
