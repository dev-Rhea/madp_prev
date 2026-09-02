package com.madp.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.LogMessageWaitStrategy;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;

/**
 * 통합 테스트 공통 기반. <b>진짜 PostgreSQL과 Redis를 띄운다.</b>
 *
 * <h2>왜 필요한가</h2>
 * 이 프로젝트에서 DB 없이 확인할 수 없는 것이 셋 있고, 셋 다 조용히 깨지는 종류다.
 *
 * <ol>
 *   <li><b>마이그레이션이 도는가.</b> V1~V5는 Hibernate 방언 소스를 읽어 타입을
 *       맞춰 쓴 것이지 실행해 본 것이 아니다. 컬럼 타입이 하나 어긋나면
 *       {@code ddl-auto=validate}가 부팅을 막는다.</li>
 *   <li><b>시퀀스 할당이 맞는가.</b> 엔티티의 {@code allocationSize}와 DDL의
 *       {@code INCREMENT BY}가 어긋나면 ID가 충돌한다.</li>
 *   <li><b>위험도 SQL이 Java와 같은 답을 내는가.</b> 같은 판정식이 두 곳에 산다.
 *       Querydsl CASE는 DB 없이 평가할 수 없다.</li>
 * </ol>
 *
 * <h2>컨테이너를 static으로 두는 이유</h2>
 * JVM 하나에서 한 번만 뜨고 모든 테스트 클래스가 공유한다. 클래스마다 띄우면
 * PostgreSQL 기동만 반복해 몇 분이 날아간다. Spring 컨텍스트 캐시도 같은 이유로
 * 공유되므로, 상속받는 쪽이 {@code @DirtiesContext}를 함부로 붙이면 안 된다.
 *
 * <p><b>{@code @Testcontainers} 확장을 쓰지 않는다.</b> 그 확장은 컨테이너 수명을
 * 테스트 클래스에 묶는데, 여기서는 JVM 전체에 묶어야 한다. 직접 {@code start()}하고
 * 종료는 별도로 하지 않는다 — 재사용을 켰으므로 컨테이너는 일부러 살려 둔다.
 * (재사용이 꺼져 있으면 Ryuk이 치운다.)
 *
 * <h2>{@code PostgreSQLContainer} 대신 {@code GenericContainer}인 이유</h2>
 * {@code PostgreSQLContainer}는 {@code org.testcontainers:postgresql} 모듈에 있다.
 * 그 클래스가 해주는 일은 셋 — 환경변수 설정, 포트 노출, <b>기동 완료 판정</b>인데
 * 앞의 둘은 그냥 쓰면 되고 마지막 하나만 주의하면 된다. 의존성을 하나 덜 들이는
 * 대신 그 하나를 명시적으로 적는다.
 *
 * <p>PostgreSQL은 초기화 중에 <b>한 번 재시작한다.</b> "ready to accept connections"가
 * 두 번 찍히므로 첫 번째에 붙으면 초기화 도중의 서버를 잡는다.
 * {@code withTimes(2)}가 그것을 막는다 — {@code PostgreSQLContainer}가 하는 일과
 * 정확히 같다.
 *
 * <h2>재사용({@code withReuse})</h2>
 * 켜 두면 컨테이너가 JVM 종료 후에도 살아 있어 다음 실행이 기동을 건너뛴다.
 * 로컬에서 통합 테스트를 반복해 돌 때 매번 20초씩 아끼는 값이다. 쓰려면
 * {@code ~/.testcontainers.properties}에 {@code testcontainers.reuse.enable=true}가
 * 있어야 하고, 없으면 <b>조용히 무시되고</b> 평소처럼 새로 뜬다.
 *
 * <p><b>Flyway와 함께 쓸 때 주의할 것이 있다.</b> 재사용된 컨테이너는 지난 실행의
 * 스키마를 그대로 갖고 있다. 마이그레이션 파일을 고치면 Flyway가 체크섬 불일치로
 * 실패하거나, 새 파일만 적용해 <b>실제 배포와 다른 상태</b>를 만든다.
 * 마이그레이션을 건드렸다면 컨테이너를 지우고 다시 시작해야 한다.
 *
 * <pre>
 *   docker rm -f $(docker ps -aq --filter label=org.testcontainers=true)
 * </pre>
 *
 * <p>CI에서는 켜지 않는다. 매번 깨끗한 상태로 시작하는 것이 CI의 존재 이유다.
 *
 * <h2>테스트 격리</h2>
 * 스키마는 한 번만 만들고 <b>데이터는 각 테스트가 스스로 치운다.</b> 매번 컨테이너를
 * 새로 만들거나 Flyway를 다시 돌리면 느리고, {@code @Transactional} 롤백은 배치처럼
 * 자체 트랜잭션을 여는 코드를 검증하지 못한다.
 */
@SpringBootTest
@ActiveProfiles("integration")
public abstract class IntegrationTestSupport {

    /**
     * 운영과 같은 major 버전이어야 한다. 시퀀스·{@code generate_series}·인덱스 계획은
     * 버전에 따라 다르게 동작할 수 있고, 그걸 확인하려고 컨테이너를 띄우는 것이다.
     */
    private static final DockerImageName POSTGRES_IMAGE =
            DockerImageName.parse("postgres:16-alpine");

    private static final DockerImageName REDIS_IMAGE =
            DockerImageName.parse("redis:7-alpine");

    private static final String DB_NAME = "madp";
    private static final String DB_USER = "madp";
    private static final String DB_PASSWORD = "madp";

    private static final int POSTGRES_PORT = 5432;
    private static final int REDIS_PORT = 6379;

    private static final Duration STARTUP_TIMEOUT = Duration.ofMinutes(2);

    protected static final GenericContainer<?> POSTGRES =
            new GenericContainer<>(POSTGRES_IMAGE)
                    .withEnv("POSTGRES_DB", DB_NAME)
                    .withEnv("POSTGRES_USER", DB_USER)
                    .withEnv("POSTGRES_PASSWORD", DB_PASSWORD)
                    .withExposedPorts(POSTGRES_PORT)
                    .withReuse(true)
                    .waitingFor(new LogMessageWaitStrategy()
                            .withRegEx(".*database system is ready to accept connections.*\\s")
                            .withTimes(2)
                            .withStartupTimeout(STARTUP_TIMEOUT));

    protected static final GenericContainer<?> REDIS =
            new GenericContainer<>(REDIS_IMAGE)
                    .withExposedPorts(REDIS_PORT)
                    .withReuse(true);

    static {
        POSTGRES.start();
        REDIS.start();
    }

    /**
     * {@code reWriteBatchedInserts}를 붙이는 이유 — 이 옵션이 없으면
     * {@code MrpBulkInsert}의 {@code batchUpdate}가 다중 VALUES 한 문장으로 다시
     * 쓰이지 않는다. 운영 URL과 같은 옵션이어야 여기서 잰 것이 의미를 갖는다.
     */
    protected static String jdbcUrl() {
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(POSTGRES_PORT) + "/" + DB_NAME
                + "?reWriteBatchedInserts=true";
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", IntegrationTestSupport::jdbcUrl);
        registry.add("spring.datasource.username", () -> DB_USER);
        registry.add("spring.datasource.password", () -> DB_PASSWORD);

        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(REDIS_PORT));

        // 배치가 컨텍스트 기동만으로 돌아버리면 테스트가 서로를 밟는다
        registry.add("spring.batch.job.enabled", () -> false);
        registry.add("madp.scm.mrp.auto-trigger.enabled", () -> false);
    }
}
