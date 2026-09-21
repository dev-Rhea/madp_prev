package com.madp.remote.master;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConsumerAwareRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;

import java.time.Duration;
import java.util.Map;

import static com.madp.remote.master.MasterConsumerGroups.DEMAND;
import static com.madp.remote.master.MasterConsumerGroups.PRODUCTION;
import static com.madp.remote.master.MasterConsumerGroups.SCM;

/**
 * master 이벤트 소비 (MSA ④). master가 별도 프로세스일 때 scm · production · demand의
 * Read-Model과 LLC 표시가 이 경로로 들어온다.
 *
 * <h2>소비자 그룹이 셋이다</h2>
 * scm({@code madp-scm}) · production({@code madp-production}) · demand({@code madp-demand})는
 * 서로 다른 서비스라 같은 레코드를 각자 한 번씩 받는다. 한 그룹으로 묶으면
 * 파티션이 셋에게 나뉘어 각자 일부만 받는다. 지금은 한 프로세스에 있지만, 떼어 낼 때 그룹을 바꾸면 오프셋이 처음부터 다시 시작된다 —
 * 처음부터 나눠 둔다.
 *
 * <p>이 클래스는 소비자·DLT 인프라만 만든다. 리스너는 {@link MasterEventListeners}에 있다 —
 * 설정 클래스가 반영 코드를 생성자로 받으면, 그 반영 코드를 부르는 DLT 재처리 빈이 아직
 * 만들어지는 중인 설정 클래스를 다시 찾게 된다(순환).
 *
 * <h2>최소 한 번</h2>
 * 오프셋은 반영이 끝난 뒤 커밋된다. 반영 도중 죽으면 같은 레코드가 다시 오고, 중복은
 * {@code processed_event}가 걸러낸다 (MSA ②).
 *
 * <h2>실패 — DLT</h2>
 * 반영이 실패하면 {@link DeadLetters}의 분류대로 다시 시도하거나 그룹의 DLT
 * ({@code <그룹>.dlt})로 보내고 다음 레코드로 넘어간다. 한 레코드가 파티션 전체를 세우지 않게
 * 하되, 넘긴 것을 로그에만 남기지 않는다. 오프셋은 DLT 발행이 확인된 뒤에 커밋되므로 DLT로도
 * 못 보내면 넘어가지 않는다. 재처리는 {@link DeadLetterController}.
 *
 * <p>DLT가 생기기 전에는 세 번 실패한 레코드를 로그로만 남기고 {@code /reconcile}이 잡기를
 * 기다렸다. 상태 스냅샷은 그렇게 메울 수 있지만 {@code master.bom.changed}는 상태가 아니라
 * 사건이라 재발행으로 되살아나지 않는다 — 잃으면 LLC 재계산 표시가 영영 빠진다.
 *
 * <h2>세션 타임아웃 10초</h2>
 * 기본값은 45초다. 프로세스가 비정상 종료되면 그 소비자는 세션이 끝날 때까지 그룹에 남고,
 * 재기동한 소비자는 그 자리가 빌 때까지 파티션을 받지 못한다. 강제 종료 후 재기동 리허설에서
 * master 변경이 Read-Model에 닿기까지 26초가 걸렸다 — 그 대부분이 이 대기였다.
 *
 * <h2>{@code auto.offset.reset=earliest}</h2>
 * 소비자 그룹이 처음 뜰 때 토픽의 처음부터 읽는다. 소비자가 늦게 떠도 그 전에 발행된 스냅샷을
 * 놓치지 않는다.
 */
@Configuration
@EnableKafka
@ConditionalOnProperty(name = "madp.master.remote", havingValue = "true")
public class MasterEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(MasterEventConsumer.class);

    @Bean
    public ConsumerFactory<String, String> masterEventConsumerFactory(
            @Value("${madp.kafka.bootstrap-servers}") String bootstrapServers) {
        return new DefaultKafkaConsumerFactory<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG, SCM,
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false,
                ConsumerConfig.SESSION_TIMEOUT_MS_CONFIG, 10_000,
                ConsumerConfig.HEARTBEAT_INTERVAL_MS_CONFIG, 3_000));
    }

    /** DLT 발행용. 릴레이와 같은 이유로 {@code acks=all} · 멱등이다 — DLT에서 잃으면 끝이다. */
    @Bean
    public KafkaTemplate<String, String> deadLetterKafkaTemplate(
            @Value("${madp.kafka.bootstrap-servers}") String bootstrapServers) {
        return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.ACKS_CONFIG, "all",
                ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true,
                ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 30_000,
                ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 10_000)));
    }

    @Bean
    public KafkaAdmin deadLetterKafkaAdmin(
            @Value("${madp.kafka.bootstrap-servers}") String bootstrapServers) {
        return new KafkaAdmin(Map.of("bootstrap.servers", bootstrapServers));
    }

    /**
     * 브로커의 토픽 자동 생성이 꺼져 있어 미리 만든다.
     *
     * <p>파티션 하나 — 실패는 드물고, 하나면 DLT 안의 순서가 곧 실패한 순서다.
     * 보존 기간은 무기한이 기본이다. 브로커 기본(7일)이면 연휴 동안 쌓인 실패가 사람이 보기
     * 전에 조용히 사라진다.
     */
    @Bean
    public KafkaAdmin.NewTopics deadLetterTopics(
            @Value("${madp.kafka.replication-factor:1}") short replicationFactor,
            @Value("${madp.kafka.dlt.retention-ms:-1}") long retentionMs) {
        return new KafkaAdmin.NewTopics(MasterConsumerGroups.IDS.stream()
                .map(group -> new NewTopic(DeadLetters.topicOf(group), 1, replicationFactor)
                        .configs(Map.of(TopicConfig.RETENTION_MS_CONFIG, Long.toString(retentionMs))))
                .toArray(NewTopic[]::new));
    }

    @Bean
    public DeadLetterReplayer deadLetterReplayer(
            ConsumerFactory<String, String> masterEventConsumerFactory,
            MasterConsumerGroups groups,
            @Value("${madp.kafka.dlt.read-timeout-ms:10000}") long readTimeoutMs) {
        return new DeadLetterReplayer(
                groupId -> masterEventConsumerFactory.createConsumer(groupId, "dlt-replay"),
                groups, Duration.ofMillis(readTimeoutMs));
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> scmListenerFactory(
            ConsumerFactory<String, String> masterEventConsumerFactory,
            KafkaTemplate<String, String> deadLetterKafkaTemplate,
            @Value("${madp.kafka.consumer-concurrency:3}") int concurrency,
            @Value("${madp.kafka.retry-interval-ms:1000}") long retryIntervalMs) {
        return listenerFactory(SCM, masterEventConsumerFactory, deadLetterKafkaTemplate,
                concurrency, retryIntervalMs);
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> productionListenerFactory(
            ConsumerFactory<String, String> masterEventConsumerFactory,
            KafkaTemplate<String, String> deadLetterKafkaTemplate,
            @Value("${madp.kafka.consumer-concurrency:3}") int concurrency,
            @Value("${madp.kafka.retry-interval-ms:1000}") long retryIntervalMs) {
        return listenerFactory(PRODUCTION, masterEventConsumerFactory, deadLetterKafkaTemplate,
                concurrency, retryIntervalMs);
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> demandListenerFactory(
            ConsumerFactory<String, String> masterEventConsumerFactory,
            KafkaTemplate<String, String> deadLetterKafkaTemplate,
            @Value("${madp.kafka.consumer-concurrency:3}") int concurrency,
            @Value("${madp.kafka.retry-interval-ms:1000}") long retryIntervalMs) {
        return listenerFactory(DEMAND, masterEventConsumerFactory, deadLetterKafkaTemplate,
                concurrency, retryIntervalMs);
    }

    /**
     * 그룹마다 팩토리를 따로 두는 것은 DLT 목적지 때문이다. 발행기가 받는 것은 레코드와
     * 예외뿐이라 어느 그룹에서 실패했는지 알 수 없다.
     */
    private static ConcurrentKafkaListenerContainerFactory<String, String> listenerFactory(
            String group, ConsumerFactory<String, String> consumerFactory,
            KafkaTemplate<String, String> deadLetterTemplate, int concurrency, long retryIntervalMs) {
        // 파티션 -1: 브로커가 키로 고른다. 원래 토픽과 파티션 수가 달라도 된다
        DeadLetterPublishingRecoverer publisher = new DeadLetterPublishingRecoverer(deadLetterTemplate,
                (record, e) -> new TopicPartition(DeadLetters.topicOf(group), -1));
        ConsumerAwareRecordRecoverer recoverer = (record, consumer, e) -> {
            log.error("master event sent to {}: topic={}, partition={}, offset={}, key={}",
                    DeadLetters.topicOf(group), record.topic(), record.partition(),
                    record.offset(), record.key(), e);
            publisher.accept(record, consumer, e);
        };

        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setConcurrency(concurrency);
        factory.setCommonErrorHandler(DeadLetters.errorHandler(recoverer, retryIntervalMs));
        return factory;
    }
}
