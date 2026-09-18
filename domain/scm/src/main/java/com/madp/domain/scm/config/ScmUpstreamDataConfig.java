package com.madp.domain.scm.config;

import com.madp.common.api.BomQueryPort;
import com.madp.common.api.ItemQueryPort;
import com.madp.domain.scm.application.ScmMasterData;
import com.madp.domain.scm.infrastructure.readmodel.ReadModelBomQueryAdapter;
import com.madp.domain.scm.infrastructure.readmodel.ReadModelItemQueryAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * scm이 품목·BOM을 어디서 읽을지 정한다 (MSA ③).
 *
 * <p>{@code madp.scm.read-model.enabled}
 * <ul>
 *   <li>{@code false}(기본) — master 구현을 그대로 넘긴다. 지금까지와 같다</li>
 *   <li>{@code true} — {@code scm_db.rm_item} · {@code rm_bom}을 읽는다. master가 분리돼도
 *       scm이 도는 상태다</li>
 * </ul>
 *
 * <p><b>스위치로 둔 이유는 대조다.</b> 같은 데이터로 두 번 MRP를 돌려 결과가 같은지 볼 수
 * 있고, Read-Model이 어긋났을 때 되돌릴 길이 있다. 켜기 전에 Read-Model을 채워야 한다 —
 * 비어 있으면 MRP가 품목을 하나도 못 찾는다.
 *
 * <p>여기서 만든 빈은 {@code defaultCandidate = false}다. 한정자 없이 {@code ItemQueryPort}를
 * 받는 쪽(production 등)은 여전히 master 구현 하나만 본다.
 */
@Configuration
public class ScmMasterDataConfig {

    private static final Logger log = LoggerFactory.getLogger(ScmMasterDataConfig.class);

    private final boolean readModelEnabled;

    public ScmMasterDataConfig(@Value("${madp.scm.read-model.enabled:false}") boolean enabled) {
        this.readModelEnabled = enabled;
        log.info("scm master data source: {}", enabled ? "read model (scm_db.rm_*)" : "master");
    }

    @Bean(defaultCandidate = false)
    @ScmMasterData
    public ItemQueryPort scmItemQueryPort(ItemQueryPort masterItemQueryPort, JdbcTemplate jdbc) {
        return readModelEnabled ? new ReadModelItemQueryAdapter(jdbc) : masterItemQueryPort;
    }

    @Bean(defaultCandidate = false)
    @ScmMasterData
    public BomQueryPort scmBomQueryPort(BomQueryPort masterBomQueryPort, JdbcTemplate jdbc) {
        return readModelEnabled ? new ReadModelBomQueryAdapter(jdbc) : masterBomQueryPort;
    }
}
