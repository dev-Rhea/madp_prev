package com.madp.domain.demand.config;

import com.madp.common.api.ItemQueryPort;
import com.madp.domain.demand.application.MasterData;
import com.madp.domain.demand.infrastructure.readmodel.ReadModelItemQueryAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * demand가 품목을 어디서 읽을지 정한다.
 *
 * <p>{@code madp.demand.read-model.enabled}
 * <ul>
 *   <li>{@code false}(기본) — master 구현을 넘긴다</li>
 *   <li>{@code true} — {@code demand_db.rm_item}을 읽는다. master가 멈춰도 수요계획 등록이 된다</li>
 * </ul>
 *
 * <p>demand가 master에 묻는 것은 "이 품목이 있는가" 한 가지다. 그 한 번이 master 장애 때
 * 수요계획 등록을 막고 있었다.
 */
@Configuration
public class DemandMasterDataConfig {

    private static final Logger log = LoggerFactory.getLogger(DemandMasterDataConfig.class);

    private final boolean readModelEnabled;

    public DemandMasterDataConfig(
            @Value("${madp.demand.read-model.enabled:false}") boolean enabled) {
        this.readModelEnabled = enabled;
        log.info("demand master data source: {}",
                enabled ? "read model (demand_db.rm_item)" : "master");
    }

    @Bean(defaultCandidate = false)
    @MasterData
    public ItemQueryPort demandItemQueryPort(ItemQueryPort masterItemQueryPort, JdbcTemplate jdbc) {
        return readModelEnabled ? new ReadModelItemQueryAdapter(jdbc) : masterItemQueryPort;
    }
}
