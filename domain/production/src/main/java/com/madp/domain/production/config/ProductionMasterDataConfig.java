package com.madp.domain.production.config;

import com.madp.common.api.CalendarQueryPort;
import com.madp.common.api.ItemQueryPort;
import com.madp.common.api.LineQueryPort;
import com.madp.domain.production.application.MasterData;
import com.madp.domain.production.infrastructure.readmodel.ReadModelCalendarQueryAdapter;
import com.madp.domain.production.infrastructure.readmodel.ReadModelItemQueryAdapter;
import com.madp.domain.production.infrastructure.readmodel.ReadModelLineQueryAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * production이 품목·라인·캘린더를 어디서 읽을지 정한다.
 *
 * <p>{@code madp.production.read-model.enabled}
 * <ul>
 *   <li>{@code false}(기본) — master 구현을 넘긴다. master가 같은 프로세스면 직접, 떨어져
 *       있으면({@code madp.master.remote=true}) HTTP 클라이언트다</li>
 *   <li>{@code true} — {@code production_db.rm_*}를 읽는다. <b>master가 멈춰도 계획 등록과
 *       생산순서가 돈다</b> — MSA ④에서 잰 가장 큰 비용이 이것이었다</li>
 * </ul>
 *
 * <p>scm의 {@code ScmUpstreamDataConfig}와 같은 구조다. 세 포트를 한 스위치로 묶는 이유도
 * 같다 — 한 요청 안에서 품목은 Read-Model, 라인은 master처럼 시점이 섞이지 않게.
 *
 * <p>여기서 만든 빈은 {@code defaultCandidate = false}다. 한정자 없이 포트를 받는 쪽(demand
 * 등)은 여전히 master 구현만 본다.
 */
@Configuration
public class ProductionMasterDataConfig {

    private static final Logger log = LoggerFactory.getLogger(ProductionMasterDataConfig.class);

    private final boolean readModelEnabled;

    public ProductionMasterDataConfig(
            @Value("${madp.production.read-model.enabled:false}") boolean enabled) {
        this.readModelEnabled = enabled;
        log.info("production master data source: {}",
                enabled ? "read model (production_db.rm_*)" : "master");
    }

    @Bean(defaultCandidate = false)
    @MasterData
    public ItemQueryPort productionItemQueryPort(ItemQueryPort masterItemQueryPort,
                                                 JdbcTemplate jdbc) {
        return readModelEnabled ? new ReadModelItemQueryAdapter(jdbc) : masterItemQueryPort;
    }

    @Bean(defaultCandidate = false)
    @MasterData
    public LineQueryPort productionLineQueryPort(LineQueryPort masterLineQueryPort,
                                                 JdbcTemplate jdbc) {
        return readModelEnabled ? new ReadModelLineQueryAdapter(jdbc) : masterLineQueryPort;
    }

    @Bean(defaultCandidate = false)
    @MasterData
    public CalendarQueryPort productionCalendarQueryPort(CalendarQueryPort masterCalendarQueryPort,
                                                         JdbcTemplate jdbc) {
        return readModelEnabled ? new ReadModelCalendarQueryAdapter(jdbc) : masterCalendarQueryPort;
    }
}
