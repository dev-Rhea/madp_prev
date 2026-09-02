package com.madp.startup;

import java.util.Optional;
import java.util.function.Predicate;

/**
 * Flyway가 실제로 배선됐는지 판정한다. Spring에 의존하지 않는 순수 로직이다.
 *
 * <h2>왜 필요한가</h2>
 * {@code application.yml}의 {@code spring.flyway.*} 블록은 <b>조용히 무시될 수 있다.</b>
 * Boot 4.x가 Flyway 자동 설정을 {@code spring-boot-flyway} 모듈로 분리해서,
 * {@code flyway-core}만 있으면 설정이 읽히지도 않고 마이그레이션이 아예 돌지 않는다.
 *
 * <p>문제는 그때 나오는 오류가 엉뚱한 곳을 가리킨다는 것이다. 마이그레이션이 안 돌면
 * 테이블이 없고, 그러면 {@code ddl-auto: validate}가
 * <i>"Schema-validation: missing table [master_db.item]"</i>로 죽는다. 이 메시지는
 * <b>엔티티나 Hibernate 설정을 보게 만든다</b> — 원인은 빠진 의존성 한 줄인데.
 *
 * <p>그래서 진짜 원인을 부팅 시점에 이름으로 말해 준다.
 *
 * <h2>왜 리플렉션인가</h2>
 * 이 검사가 잡아야 할 경우 중 하나가 <b>Flyway 클래스가 아예 없는 것</b>이다.
 * {@code org.flywaydb.core.Flyway}를 직접 import하면 그 경우에 이 클래스 자체가
 * {@code NoClassDefFoundError}로 죽어 아무것도 알려주지 못한다.
 */
public final class FlywayWiringCheck {

    /** 마이그레이션 엔진 본체. */
    public static final String CORE = "org.flywaydb.core.Flyway";

    /** Boot 4.x — 별도 모듈로 분리된 위치. */
    public static final String AUTOCONFIG_BOOT4 =
            "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration";

    /** Boot 3.x — 통합 autoconfigure 안에 있던 위치. 버전이 어긋난 것을 구분하려고 본다. */
    public static final String AUTOCONFIG_BOOT3 =
            "org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration";

    private FlywayWiringCheck() {
    }

    /**
     * @param enabled       {@code spring.flyway.enabled}
     * @param classPresent  클래스가 클래스패스에 있는지
     * @param flywayBeanPresent 컨텍스트에 Flyway 빈이 있는지
     * @return 문제가 있으면 그 설명, 없으면 비어 있음
     */
    public static Optional<String> diagnose(boolean enabled,
                                            Predicate<String> classPresent,
                                            boolean flywayBeanPresent) {
        if (!enabled) {
            // 끈 것은 의도다. 켜 두고 안 도는 것만 문제다
            return Optional.empty();
        }

        if (!classPresent.test(CORE)) {
            return Optional.of(message(
                    "flyway-core가 클래스패스에 없다",
                    "org.flywaydb:flyway-core 와 org.flywaydb:flyway-database-postgresql 을 추가한다"));
        }

        boolean boot4 = classPresent.test(AUTOCONFIG_BOOT4);
        boolean boot3 = classPresent.test(AUTOCONFIG_BOOT3);

        if (!boot4 && !boot3) {
            return Optional.of(message(
                    "flyway-core는 있는데 자동 설정 모듈이 없다 — "
                            + "spring.flyway.* 설정이 전부 무시되고 마이그레이션이 돌지 않는다",
                    "org.springframework.boot:spring-boot-flyway 를 추가한다 "
                            + "(Boot 4.x에서 분리된 모듈이다)"));
        }

        if (!boot4) {
            return Optional.of(message(
                    "Boot 3.x 위치에서만 자동 설정이 발견됐다 — 의존성 버전이 어긋나 있다",
                    "spring-boot-flyway 를 Boot 4.x 버전으로 맞춘다"));
        }

        if (!flywayBeanPresent) {
            return Optional.of(message(
                    "자동 설정은 있는데 Flyway 빈이 만들어지지 않았다 — 조건 평가에서 빠졌다",
                    "DataSource가 있는지, spring.flyway.enabled 를 덮어쓰는 프로파일이 "
                            + "없는지 확인한다. --debug 로 띄우면 조건 평가 결과가 나온다"));
        }

        return Optional.empty();
    }

    private static String message(String problem, String remedy) {
        return """
                Flyway가 배선되지 않았다: %s

                  조치: %s

                이대로 두면 마이그레이션이 돌지 않아 테이블이 없고, ddl-auto=validate가
                "missing table" 로 죽는다. 그 메시지는 엔티티를 가리키지만 원인은 여기다."""
                .formatted(problem, remedy);
    }
}
