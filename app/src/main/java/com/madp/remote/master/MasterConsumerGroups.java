package com.madp.remote.master;

import com.madp.common.jpa.inbox.EventConsumerGuard.Outcome;
import com.madp.common.jpa.inbox.EventEnvelope;
import com.madp.domain.demand.infrastructure.readmodel.DemandReadModelProjector;
import com.madp.domain.production.infrastructure.readmodel.ProductionReadModelProjector;
import com.madp.domain.scm.infrastructure.readmodel.ReadModelProjector;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * master 이벤트의 소비자 그룹과 그룹마다의 반영 코드.
 *
 * <p>Kafka 리스너와 DLT 재처리가 <b>같은 것</b>을 부른다. 재처리가 따로 반영 코드를 고르면
 * 리스너와 어긋날 수 있다.
 */
@Component
@ConditionalOnProperty(name = "madp.master.remote", havingValue = "true")
public class MasterConsumerGroups implements DeadLetterReplayer.Projection {

    static final String SCM = "madp-scm";
    static final String PRODUCTION = "madp-production";
    static final String DEMAND = "madp-demand";

    /** DLT 토픽을 만들 때 쓴다 — 반영 코드가 만들어지기 전에 필요하다. */
    static final List<String> IDS = List.of(SCM, PRODUCTION, DEMAND);

    private final Map<String, Function<EventEnvelope, Outcome>> projectors = new LinkedHashMap<>();
    private final ObjectMapper objectMapper;

    public MasterConsumerGroups(ReadModelProjector scm,
                                ProductionReadModelProjector production,
                                DemandReadModelProjector demand,
                                ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        projectors.put(SCM, scm::project);
        projectors.put(PRODUCTION, production::project);
        projectors.put(DEMAND, demand::project);
    }

    public Set<String> ids() {
        return projectors.keySet();
    }

    /**
     * 레코드 값(봉투 JSON) 하나를 그 그룹의 Read-Model에 반영한다.
     *
     * @return 구독하지 않는 이벤트면 null
     */
    @Override
    public Outcome project(String group, String json) {
        Function<EventEnvelope, Outcome> projector = projectors.get(group);
        if (projector == null) {
            throw new IllegalArgumentException("unknown consumer group: " + group);
        }
        return projector.apply(objectMapper.readValue(json, EventEnvelope.class));
    }
}
