package com.madp.domain.scm.infrastructure.inbox;

import com.madp.common.jpa.inbox.EventConsumerGuard;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code scm_db.processed_event}로 판정하는 소비자 방어.
 *
 * <p>scm은 master(품목·BOM·캘린더)와 production(생산계획)을 구독한다.
 *
 * <p>아웃박스와 같은 이유로 모듈마다 타입을 따로 둔다. 한정자를 잘못 쓰면 다른 서비스의
 * {@code processed_event}에 기록되고, 서비스를 나누는 순간 중복 판정이 통째로 어긋난다.
 */
@Component
public class ScmEventGuard extends EventConsumerGuard {

    public ScmEventGuard(JdbcTemplate jdbcTemplate) {
        super(jdbcTemplate, "scm_db");
    }
}
