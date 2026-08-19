package com.madp.domain.production.config;

import com.madp.domain.production.domain.service.DailyPlanDistributor;
import com.madp.domain.production.domain.service.ForecastConsumptionCalculator;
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
}
