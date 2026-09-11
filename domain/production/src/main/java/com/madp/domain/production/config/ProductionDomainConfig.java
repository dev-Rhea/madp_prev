package com.madp.domain.production.config;

import com.madp.domain.production.domain.service.DailyPlanDistributor;
import com.madp.domain.production.domain.service.ForecastConsumptionCalculator;
import com.madp.domain.production.domain.service.ProductionSequencer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 순수 도메인 서비스 빈 등록.
 *
 * <p>계산기들은 Spring을 모른다 (ADR-0002). 여기서 조립만 한다.
 */
@Configuration
public class ProductionDomainConfig {

    @Bean
    public DailyPlanDistributor dailyPlanDistributor() {
        return new DailyPlanDistributor();
    }

    @Bean
    public ForecastConsumptionCalculator forecastConsumptionCalculator() {
        return new ForecastConsumptionCalculator();
    }

    /**
     * 생산순서 계산기.
     *
     * <p>이 등록이 빠져 있어 앱이 뜨지 않았다 — {@code ProductionSequenceService}가
     * 생성자로 받는데 줄 빈이 없었다. 단위 테스트는 {@code new}로 직접 만들어 쓰므로
     * 컨텍스트를 띄우기 전까지는 드러나지 않는다.
     */
    @Bean
    public ProductionSequencer productionSequencer() {
        return new ProductionSequencer();
    }
}
