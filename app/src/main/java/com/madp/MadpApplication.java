package com.madp;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationExcludeFilter;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * 진입점.
 *
 * <p>모듈 4개(master · demand · production · scm)와 common을 한 프로세스로 띄우는
 * <b>모듈러 모놀리스</b>다. 패키지가 전부 {@code com.madp} 아래라 기본 스캔이 전부를
 * 덮는다 — 모듈별로 스캔 범위를 나열하지 않는다.
 *
 * <p>여기서 컴포넌트 스캔이 모듈 경계를 지켜주지는 않는다. 그건 ArchUnit
 * ({@code ModuleDependencyTest})이 한다. 이 클래스는 조립만 한다.
 *
 * <p><b>스키마는 Flyway가 만든다.</b> {@code ddl-auto}는 {@code validate}여야 하고
 * 그보다 강한 값을 주면 안 된다 — 마이그레이션과 엔티티가 갈라진 것을 잡아내는
 * 유일한 장치가 그 검증이다.
 *
 * <p><b>{@code @SpringBootApplication}을 풀어 쓴 이유</b>는 스캔 제외 필터 하나다 (MSA ④).
 * master 서비스의 진입점은 항상 빼고, {@code madp.master.remote=true}면 master 모듈도 뺀다 —
 * {@link RemoteMasterExcludeFilter}. 나머지 두 필터는 {@code @SpringBootApplication}이 거는 것과 같다.
 */
@SpringBootConfiguration
@EnableAutoConfiguration
@ComponentScan(excludeFilters = {
        @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
        @ComponentScan.Filter(type = FilterType.CUSTOM, classes = AutoConfigurationExcludeFilter.class),
        @ComponentScan.Filter(type = FilterType.CUSTOM, classes = RemoteMasterExcludeFilter.class)})
@EnableJpaRepositories(basePackages = "com.madp", excludeFilters =
        @ComponentScan.Filter(type = FilterType.CUSTOM, classes = RemoteMasterExcludeFilter.class))
@ConfigurationPropertiesScan
public class MadpApplication {

    public static void main(String[] args) {
        SpringApplication.run(MadpApplication.class, args);
    }
}
