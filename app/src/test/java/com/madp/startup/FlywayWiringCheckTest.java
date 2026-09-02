package com.madp.startup;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import static com.madp.startup.FlywayWiringCheck.AUTOCONFIG_BOOT3;
import static com.madp.startup.FlywayWiringCheck.AUTOCONFIG_BOOT4;
import static com.madp.startup.FlywayWiringCheck.CORE;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 배선이 어긋난 각 경우가 <b>서로 다른 조치</b>로 안내되는지 본다.
 *
 * <p>"Flyway가 안 돈다"만 알려주는 것으로는 부족하다. 원인이 빠진 의존성인지, 버전
 * 불일치인지, 조건 평가인지에 따라 할 일이 완전히 다르다.
 */
@DisplayName("FlywayWiringCheck — 배선 진단")
class FlywayWiringCheckTest {

    /** 클래스패스에 있다고 칠 것들을 집합으로 준다. */
    private static Predicate<String> classpath(String... present) {
        Set<String> set = Set.of(present);
        return set::contains;
    }

    private static final Predicate<String> FULLY_WIRED =
            classpath(CORE, AUTOCONFIG_BOOT4);

    @Nested
    @DisplayName("정상")
    class Wired {

        @Test
        @DisplayName("★ 코어·자동설정·빈이 전부 있으면 통과한다")
        void everythingPresent() {
            assertThat(FlywayWiringCheck.diagnose(true, FULLY_WIRED, true))
                    .isEmpty();
        }

        @Test
        @DisplayName("enabled=false면 아무것도 보지 않는다 — 끈 것은 의도다")
        void disabledIsDeliberate() {
            assertThat(FlywayWiringCheck.diagnose(false, classpath(), false))
                    .as("의존성이 하나도 없어도 통과해야 한다")
                    .isEmpty();
        }
    }

    @Nested
    @DisplayName("배선 누락")
    class Missing {

        @Test
        @DisplayName("flyway-core가 없으면 그것부터 말한다")
        void coreMissing() {
            Optional<String> problem =
                    FlywayWiringCheck.diagnose(true, classpath(), false);

            assertThat(problem).isPresent();
            assertThat(problem.get())
                    .contains("flyway-core")
                    .contains("org.flywaydb:flyway-core");
        }

        @Test
        @DisplayName("★ 코어만 있고 자동설정 모듈이 없는 경우 — 가장 흔하고 가장 조용한 실패")
        void autoConfigModuleMissing() {
            Optional<String> problem =
                    FlywayWiringCheck.diagnose(true, classpath(CORE), false);

            assertThat(problem).isPresent();
            assertThat(problem.get())
                    .as("조치가 모듈 이름을 정확히 짚어야 한다")
                    .contains("spring-boot-flyway")
                    .contains("무시");
        }

        @Test
        @DisplayName("Boot 3.x 위치에서만 발견되면 버전 불일치로 안내한다")
        void onlyBoot3Location() {
            Optional<String> problem =
                    FlywayWiringCheck.diagnose(true, classpath(CORE, AUTOCONFIG_BOOT3), false);

            assertThat(problem).isPresent();
            assertThat(problem.get())
                    .contains("버전")
                    .doesNotContain("추가한다");
        }

        @Test
        @DisplayName("자동설정은 있는데 빈이 없으면 조건 평가를 보라고 한다")
        void beanMissingDespiteAutoConfig() {
            Optional<String> problem =
                    FlywayWiringCheck.diagnose(true, FULLY_WIRED, false);

            assertThat(problem).isPresent();
            assertThat(problem.get())
                    .contains("조건 평가")
                    .contains("DataSource");
        }
    }

    @Nested
    @DisplayName("메시지 품질 — 이게 이 클래스의 존재 이유다")
    class MessageQuality {

        @Test
        @DisplayName("★ 모든 실패가 엉뚱한 곳을 보지 않게 막는 설명을 담는다")
        void everyFailureExplainsTheMisleadingSymptom() {
            var cases = java.util.List.of(
                    FlywayWiringCheck.diagnose(true, classpath(), false),
                    FlywayWiringCheck.diagnose(true, classpath(CORE), false),
                    FlywayWiringCheck.diagnose(true, classpath(CORE, AUTOCONFIG_BOOT3), false),
                    FlywayWiringCheck.diagnose(true, FULLY_WIRED, false));

            assertThat(cases).allSatisfy(problem -> {
                assertThat(problem).isPresent();
                assertThat(problem.get())
                        .as("validate가 엔티티를 가리키며 죽는다는 것을 알려야 한다")
                        .contains("missing table")
                        .contains("ddl-auto=validate");
            });
        }

        @Test
        @DisplayName("모든 실패에 조치가 붙는다")
        void everyFailureHasARemedy() {
            var cases = java.util.List.of(
                    FlywayWiringCheck.diagnose(true, classpath(), false),
                    FlywayWiringCheck.diagnose(true, classpath(CORE), false),
                    FlywayWiringCheck.diagnose(true, classpath(CORE, AUTOCONFIG_BOOT3), false),
                    FlywayWiringCheck.diagnose(true, FULLY_WIRED, false));

            assertThat(cases).allSatisfy(problem ->
                    assertThat(problem.orElseThrow()).contains("조치:"));
        }
    }
}
