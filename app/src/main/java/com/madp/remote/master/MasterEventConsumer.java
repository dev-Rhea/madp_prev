package com.madp.remote.master;

import com.madp.common.jpa.inbox.EventConsumerGuard.Outcome;
import com.madp.common.jpa.inbox.EventEnvelope;
import com.madp.domain.demand.infrastructure.readmodel.DemandReadModelProjector;
import com.madp.domain.production.infrastructure.readmodel.ProductionReadModelProjector;
import com.madp.domain.scm.infrastructure.readmodel.ReadModelProjector;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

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
 * <p>하는 일은 봉투를 되살려 {@link ReadModelProjector}에 넘기는 것뿐이다. 같은 프로세스에서
 * 커밋 뒤 받던 것과 <b>같은 봉투, 같은 반영 코드</b>다 — MSA ③에서 봉투를 먼저 만들어 둔 이유다.
 *
 * <h2>최소 한 번</h2>
 * 오프셋은 반영이 끝난 뒤 커밋된다. 반영 도중 죽으면 같은 레코드가 다시 오고, 중복은
 * {@code processed_event}가 걸러낸다 (MSA ②). 반영이 예외를 던지면 1초 간격으로 세 번
 * 다시 시도하고, 그래도 실패하면 로그를 남기고 넘어간다 — 한 레코드가 파티션 전체를 세우지
 * 않게. 넘어간 레코드는 {@code /reconcile}이 잡고 {@code /resync}가 메운다. DLT는 아직 없다.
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

    static final String GROUP = "madp-scm";
    static final String PRODUCTION_GROUP = "madp-production";
    static final String DEMAND_GROUP = "madp-demand";

    private final ReadModelProjector projector;
    private final ProductionReadModelProjector productionProjector;
    private final DemandReadModelProjector demandProjector;
    private final ObjectMapper objectMapper;

    public MasterEventConsumer(ReadModelProjector projector,
                               ProductionReadModelProjector productionProjector,
                               DemandReadModelProjector demandProjector,
                               ObjectMapper objectMapper) {
        this.projector = projector;
        this.productionProjector = productionProjector;
        this.demandProjector = demandProjector;
        this.objectMapper = objectMapper;
    }

    @Bean
    public ConsumerFactory<String, String> masterEventConsumerFactory(
            @Value("${madp.kafka.bootstrap-servers}") String bootstrapServers) {
        return new DefaultKafkaConsumerFactory<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG, GROUP,
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false,
                ConsumerConfig.SESSION_TIMEOUT_MS_CONFIG, 10_000,
                ConsumerConfig.HEARTBEAT_INTERVAL_MS_CONFIG, 3_000));
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
            ConsumerFactory<String, String> masterEventConsumerFactory,
            @Value("${madp.kafka.consumer-concurrency:3}") int concurrency) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(masterEventConsumerFactory);
        factory.setConcurrency(concurrency);
        factory.setCommonErrorHandler(new DefaultErrorHandler(
                (record, e) -> log.error("master event dropped after retries: topic={}, key={}",
                        record.topic(), record.key(), e),
                new FixedBackOff(1_000L, 3)));
        return factory;
    }

    @KafkaListener(topics = {
            "master.item.snapshot",
            "master.bom.snapshot",
            "master.calendar.snapshot",
            "master.bom.changed"})
    public void on(ConsumerRecord<String, String> record) {
        EventEnvelope envelope = objectMapper.readValue(record.value(), EventEnvelope.class);
        Outcome outcome = projector.project(envelope);
        log.debug("scm {} {} partition={} offset={} -> {}", record.topic(), record.key(),
                record.partition(), record.offset(), outcome);
    }

    /** production Read-Model. BOM은 production이 읽지 않아 구독하지 않는다. */
    @KafkaListener(groupId = PRODUCTION_GROUP, topics = {
            "master.item.snapshot",
            "master.calendar.snapshot",
            "master.line.snapshot"})
    public void onForProduction(ConsumerRecord<String, String> record) {
        EventEnvelope envelope = objectMapper.readValue(record.value(), EventEnvelope.class);
        Outcome outcome = productionProjector.project(envelope);
        log.debug("production {} {} partition={} offset={} -> {}", record.topic(), record.key(),
                record.partition(), record.offset(), outcome);
    }

    /** demand Read-Model. demand가 묻는 것은 품목 존재 하나뿐이다. */
    @KafkaListener(groupId = DEMAND_GROUP, topics = "master.item.snapshot")
    public void onForDemand(ConsumerRecord<String, String> record) {
        EventEnvelope envelope = objectMapper.readValue(record.value(), EventEnvelope.class);
        Outcome outcome = demandProjector.project(envelope);
        log.debug("demand {} {} partition={} offset={} -> {}", record.topic(), record.key(),
                record.partition(), record.offset(), outcome);
    }
}
