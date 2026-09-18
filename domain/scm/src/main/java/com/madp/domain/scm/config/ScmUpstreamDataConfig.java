package com.madp.domain.scm.config;

import com.madp.common.api.BomQueryPort;
import com.madp.common.api.CalendarQueryPort;
import com.madp.common.api.ItemQueryPort;
import com.madp.common.api.ProductionPlanQueryPort;
import com.madp.domain.scm.application.UpstreamData;
import com.madp.domain.scm.infrastructure.readmodel.ReadModelBomQueryAdapter;
import com.madp.domain.scm.infrastructure.readmodel.ReadModelCalendarQueryAdapter;
import com.madp.domain.scm.infrastructure.readmodel.ReadModelItemQueryAdapter;
import com.madp.domain.scm.infrastructure.readmodel.ReadModelProductionPlanQueryAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * scm이 품목·BOM·캘린더·확정 생산계획을 어디서 읽을지 정한다 (MSA ③).
 *
 * <p>{@code madp.scm.read-model.enabled}
 * <ul>
 *   <li>{@code false}(기본) — 원천 모듈(master, production)의 구현을 그대로 넘긴다</li>
 *   <li>{@code true} — {@code scm_db.rm_*}를 읽는다. <b>MRP가 다른 모듈의 테이블을 하나도
 *       읽지 않는다</b> — master와 production이 분리돼도 scm이 도는 상태다</li>
 * </ul>
 *
 * <p><b>스위치로 둔 이유는 대조다.</b> 같은 데이터로 두 번 MRP를 돌려 결과가 같은지 볼 수
 * 있고, Read-Model이 어긋났을 때 되돌릴 길이 있다. 켜기 전에 Read-Model을 채워야 한다 —
 * {@code GET /api/v1/scm/read-model/reconcile}이 일치를 확인한다.
 *
 * <p>네 포트를 한 스위치로 묶는다. 일부만 켜면 품목은 Read-Model, 계획은 원천처럼 서로 다른
 * 시점의 데이터가 한 회차에 섞인다.
 *
 * <p>여기서 만든 빈은 {@code defaultCandidate = false}다. 한정자 없이 포트를 받는 쪽
 * (production 등)은 여전히 원천 구현 하나만 본다.
 */
@Configuration
public class ScmUpstreamDataConfig {

    private static final Logger log = LoggerFactory.getLogger(ScmUpstreamDataConfig.class);

    private final boolean readModelEnabled;

    public ScmUpstreamDataConfig(@Value("${madp.scm.read-model.enabled:false}") boolean enabled) {
        this.readModelEnabled = enabled;
        log.info("scm upstream data source: {}",
                enabled ? "read model (scm_db.rm_*)" : "source modules");
    }

    @Bean(defaultCandidate = false)
    @UpstreamData
    public ItemQueryPort scmItemQueryPort(ItemQueryPort sourceItemQueryPort, JdbcTemplate jdbc) {
        return readModelEnabled ? new ReadModelItemQueryAdapter(jdbc) : sourceItemQueryPort;
    }

    /**
     * master가 떨어져 있으면({@code madp.master.remote=true}) 원천 BOM 포트가 없다 — 33만 행을
     * HTTP로 옮기는 구현은 두지 않았다. 그때 Read-Model이 꺼져 있으면 scm이 BOM을 읽을 곳이
     * 없으므로 부팅을 멈춘다. 첫 MRP에서 알게 되는 것보다 낫다.
     */
    @Bean(defaultCandidate = false)
    @UpstreamData
    public BomQueryPort scmBomQueryPort(ObjectProvider<BomQueryPort> sourceBomQueryPort,
                                        JdbcTemplate jdbc) {
        if (readModelEnabled) {
            return new ReadModelBomQueryAdapter(jdbc);
        }
        BomQueryPort source = sourceBomQueryPort.getIfAvailable();
        if (source == null) {
            throw new IllegalStateException("no BomQueryPort in this process (is master remote?) "
                    + "— set madp.scm.read-model.enabled=true so scm reads its read model");
        }
        return source;
    }

    @Bean(defaultCandidate = false)
    @UpstreamData
    public CalendarQueryPort scmCalendarQueryPort(CalendarQueryPort sourceCalendarQueryPort,
                                                  JdbcTemplate jdbc) {
        return readModelEnabled ? new ReadModelCalendarQueryAdapter(jdbc) : sourceCalendarQueryPort;
    }

    @Bean(defaultCandidate = false)
    @UpstreamData
    public ProductionPlanQueryPort scmProductionPlanQueryPort(
            ProductionPlanQueryPort sourceProductionPlanQueryPort, JdbcTemplate jdbc) {
        return readModelEnabled
                ? new ReadModelProductionPlanQueryAdapter(jdbc)
                : sourceProductionPlanQueryPort;
    }
}
