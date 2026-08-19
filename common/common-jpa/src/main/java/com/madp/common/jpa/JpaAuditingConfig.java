package com.madp.common.jpa;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

import java.util.Optional;

/**
 * JPA Auditing 활성화.
 *
 * <p><b>8월에는 인증이 없다.</b> 그래서 감사 주체를 고정값으로 채운다. 컬럼과 배선을
 * 지금 만들어두면 9월에 인증이 들어올 때 {@link AuditorAware} 구현 한 곳만 바꾸면 된다 —
 * 스키마 마이그레이션도, 엔티티 수정도 필요 없다.
 */
@Configuration
@EnableJpaAuditing
public class JpaAuditingConfig {

    /** 배치가 남기는 변경. */
    public static final String SYSTEM_AUDITOR = "system";

    @Bean
    public AuditorAware<String> auditorProvider() {
        // TODO(auth): SecurityContextHolder에서 사용자 ID를 꺼내도록 교체 (9월 1순위)
        return () -> Optional.of(SYSTEM_AUDITOR);
    }
}
