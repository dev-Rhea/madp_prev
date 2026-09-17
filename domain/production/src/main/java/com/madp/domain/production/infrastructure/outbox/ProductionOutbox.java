package com.madp.domain.production.infrastructure.outbox;

import com.madp.common.jpa.outbox.OutboxWriter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * {@code production_db.outbox_event} 기록기.
 *
 * <p>모듈마다 타입을 따로 둔다. 같은 {@link OutboxWriter} 타입의 빈이 모듈 수만큼 있으면
 * 주입할 때마다 한정자가 필요하고, 한정자를 잘못 쓰면 <b>다른 서비스의 아웃박스에 조용히
 * 기록된다.</b> 서비스를 분리하면 그 행은 엉뚱한 서비스의 릴레이가 발행한다.
 */
@Component
public class ProductionOutbox extends OutboxWriter {

    public ProductionOutbox(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        super(jdbcTemplate, objectMapper, "production_db");
    }
}
