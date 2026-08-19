package com.madp.domain.master.config;

import com.madp.domain.master.domain.service.BomCycleValidator;
import com.madp.domain.master.domain.service.BomTreeAssembler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 순수 도메인 서비스를 빈으로 등록한다.
 *
 * <p><b>도메인 서비스에 @Component를 붙이지 않는 이유</b> — 붙이는 순간 그 클래스가
 * Spring을 알게 되어 컨텍스트 없이는 단위 테스트를 못 돌린다. 설정값 주입은 여기서 하고
 * 도메인 서비스는 생성자로만 받는다. ArchUnit 규칙이 이걸 강제한다.
 */
@Configuration
public class MasterDomainConfig {

    @Bean
    public BomCycleValidator bomCycleValidator(
            @Value("${madp.master.bom.max-depth:20}") int maxDepth) {
        return new BomCycleValidator(maxDepth);
    }

    @Bean
    public BomTreeAssembler bomTreeAssembler(
            @Value("${madp.master.bom.max-depth:20}") int maxDepth,
            @Value("${madp.master.bom.max-explosion-rows:100000}") int maxRows) {
        return new BomTreeAssembler(maxDepth, maxRows);
    }
}
