package com.madp.remote.master;

import com.madp.common.jpa.inbox.EventConsumerGuard.Outcome;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import static com.madp.remote.master.MasterConsumerGroups.DEMAND;
import static com.madp.remote.master.MasterConsumerGroups.PRODUCTION;
import static com.madp.remote.master.MasterConsumerGroups.SCM;

/**
 * master 토픽 리스너. 그룹마다 하나다({@link MasterEventConsumer} 참고).
 *
 * <p>하는 일은 봉투를 되살려 그룹의 반영 코드에 넘기는 것뿐이다({@link MasterConsumerGroups}).
 * 같은 프로세스에서 커밋 뒤 받던 것과 <b>같은 봉투, 같은 반영 코드</b>다 — MSA ③에서 봉투를
 * 먼저 만들어 둔 이유다. 예외는 그대로 올린다. 재시도와 DLT는 컨테이너의 오류 처리기가 한다.
 */
@Component
@ConditionalOnProperty(name = "madp.master.remote", havingValue = "true")
public class MasterEventListeners {

    private static final Logger log = LoggerFactory.getLogger(MasterEventListeners.class);

    private final MasterConsumerGroups groups;

    public MasterEventListeners(MasterConsumerGroups groups) {
        this.groups = groups;
    }

    @KafkaListener(groupId = SCM, containerFactory = "scmListenerFactory", topics = {
            "master.item.snapshot",
            "master.bom.snapshot",
            "master.calendar.snapshot",
            "master.bom.changed"})
    public void onForScm(ConsumerRecord<String, String> record) {
        project(SCM, record);
    }

    /** production Read-Model. BOM은 production이 읽지 않아 구독하지 않는다. */
    @KafkaListener(groupId = PRODUCTION, containerFactory = "productionListenerFactory", topics = {
            "master.item.snapshot",
            "master.calendar.snapshot",
            "master.line.snapshot"})
    public void onForProduction(ConsumerRecord<String, String> record) {
        project(PRODUCTION, record);
    }

    /** demand Read-Model. demand가 묻는 것은 품목 존재 하나뿐이다. */
    @KafkaListener(groupId = DEMAND, containerFactory = "demandListenerFactory",
            topics = "master.item.snapshot")
    public void onForDemand(ConsumerRecord<String, String> record) {
        project(DEMAND, record);
    }

    private void project(String group, ConsumerRecord<String, String> record) {
        Outcome outcome = groups.project(group, record.value());
        log.debug("{} {} {} partition={} offset={} -> {}", group, record.topic(), record.key(),
                record.partition(), record.offset(), outcome);
    }
}
