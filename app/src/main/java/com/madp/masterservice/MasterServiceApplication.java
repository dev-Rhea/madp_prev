package com.madp.masterservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * master 서비스 진입점 (MSA ④). 모놀리식과 같은 코드에서 <b>master와 공통 모듈만</b> 띄운다.
 *
 * <h2>왜 master부터인가</h2>
 * 의존 방향이 한쪽이다. master는 다른 도메인을 참조하지 않고 나머지가 master를 참조한다.
 * 잎사귀를 먼저 떼는 것이 가장 싸다 — 8월 내내 ArchUnit이 "도메인 모듈은 서로 참조하지
 * 않는다"를 강제해 둔 덕에, 스캔 범위를 좁히는 것만으로 떨어진다.
 *
 * <h2>같은 코드, 다른 진입점</h2>
 * 별도 Gradle 모듈이 아니다. 빌드 파일 없이도 띄워 검증할 수 있게 진입점만 나눴다. 옮길 때
 * 바뀌는 것은 이 패키지의 위치뿐이다.
 *
 * <p>모놀리식({@code MadpApplication})은 이 패키지를 스캔하지 않는다
 * ({@code RemoteMasterExcludeFilter}).
 *
 * <h2>자기 DB</h2>
 * {@code madp_master}에 {@code db/master} 이력을 돌린다(프로파일 {@code master-service}).
 * 모놀리식 DB의 master_db는 쓰지 않는다. 모놀리식에서 옮겨 오는 절차는
 * {@code scripts/split-master-db.sh}.
 *
 * <h2>소유하지 않는 것</h2>
 * <ul>
 *   <li>배치 — MRP 배치는 scm 것이다</li>
 * </ul>
 */
@SpringBootConfiguration
@EnableAutoConfiguration(excludeName = {
        "org.springframework.boot.batch.autoconfigure.BatchAutoConfiguration",
        "org.springframework.boot.batch.autoconfigure.BatchJobLauncherAutoConfiguration",
        "org.springframework.boot.batch.autoconfigure.observation.BatchObservationAutoConfiguration"})
@ComponentScan(basePackages = {
        "com.madp.domain.master",
        "com.madp.common",
        "com.madp.masterservice"})
@EntityScan(basePackages = {"com.madp.domain.master", "com.madp.common.jpa"})
@EnableJpaRepositories(basePackages = "com.madp.domain.master")
@EnableScheduling
public class MasterServiceApplication {

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(MasterServiceApplication.class);
        application.setAdditionalProfiles("master-service");
        application.run(args);
    }
}
