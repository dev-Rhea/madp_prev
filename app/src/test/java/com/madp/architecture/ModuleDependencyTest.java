package com.madp.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * 모듈 경계 검증. <b>모놀리식이라 컴파일은 통과하므로, 기계적 검사가 없으면 반드시 뚫린다.</b>
 *
 * <p>여기서 막는 것들은 전부 9월 서비스 분리 비용으로 직결된다.
 * <ul>
 *   <li>도메인 간 직접 참조 → 분리 시 순환 의존이 되어 재설계</li>
 *   <li>domain → infrastructure → 도메인 로직이 DB에 묶여 이동 불가</li>
 *   <li>common → domain → 공통 모듈이 도메인을 알게 되어 전 서비스 재배포</li>
 *   <li>common-api에 Spring/JPA → Port가 아니라 구현 세부가 됨</li>
 * </ul>
 *
 * <p>CI의 필수 status check {@code archunit}이 이 클래스를 돌린다.
 */
@AnalyzeClasses(
        packages = "com.madp",
        importOptions = ImportOption.DoNotIncludeTests.class)
class ModuleDependencyTest {

    /**
     * 1. 도메인 모듈끼리 서로 참조하지 않는다.
     *
     * <p>batch는 여러 도메인을 가로지르는 오케스트레이터라 예외지만, batch가 domain을 쓰는
     * 방향이므로 이 규칙(domain 끼리)에는 애초에 걸리지 않는다.
     */
    @ArchTest
    static final ArchRule 도메인_모듈은_서로_참조하지_않는다 =
            slices().matching("com.madp.domain.(*)..")
                    .should().notDependOnEachOther()
                    .because("9월 서비스 분리 시 순환 의존이 된다. 타 도메인 조회는 common-api Port를 경유한다");

    /**
     * 2. 도메인 계층은 인프라 계층을 모른다.
     *
     * <p>엄격한 헥사고날까지는 가지 않되, 이 방향 하나만은 지킨다. 순수 도메인 서비스가
     * DB·프레임워크 없이 단위 테스트되는 근거가 여기서 나온다.
     */
    @ArchTest
    static final ArchRule 도메인_계층은_인프라를_참조하지_않는다 =
            noClasses().that().resideInAPackage("com.madp.domain.*.domain..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "com.madp.domain.*.infrastructure..", "com.madp.domain.*.api..")
                    .because("domain은 의존이 없어야 한다. Repository 인터페이스는 domain, 구현은 infrastructure");

    /** 3. 공통 모듈은 도메인을 모른다. */
    @ArchTest
    static final ArchRule 공통_모듈은_도메인을_참조하지_않는다 =
            noClasses().that().resideInAPackage("com.madp.common..")
                    .should().dependOnClassesThat().resideInAPackage("com.madp.domain..")
                    .because("공통이 도메인을 알면 무관한 변경에도 전 모듈이 재빌드된다");

    /**
     * 4. common-api는 순수하게 유지한다.
     *
     * <p>Port 인터페이스와 값 객체, 그리고 프레임워크 없는 계산 커널(calendar)만 둔다.
     * 여기에 Spring이나 JPA가 들어오는 순간 Port가 아니라 구현 세부가 되고,
     * 9월에 Feign Client로 갈아끼울 지점이 사라진다.
     */
    @ArchTest
    static final ArchRule commonApi는_Spring과_JPA에_의존하지_않는다 =
            noClasses().that().resideInAPackage("com.madp.common.api..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "org.springframework..", "jakarta.persistence..", "org.hibernate..")
                    .because("common-api는 의존 없는 순수 인터페이스와 값이어야 한다");

    /**
     * 도메인 서비스가 실제로 프레임워크 없이 테스트 가능한 상태인지 확인한다.
     *
     * <p>위 규칙들이 지켜져도 {@code domain/service}에 {@code @Service}가 붙기 시작하면
     * 순수성이 무너진다. 애너테이션 하나가 들어오는 순간 컨텍스트 없이는 못 돌린다.
     */
    @ArchTest
    static final ArchRule 순수_도메인_서비스에는_스프링_애너테이션이_없다 =
            noClasses().that().resideInAPackage("..domain.service..")
                    .should().dependOnClassesThat().resideInAPackage("org.springframework..")
                    .because("domain/service는 DB·프레임워크 없이 단위 테스트되어야 한다");

    /**
     * 7. 도메인·공통 모듈은 메시징 전송을 모른다 (MSA ④).
     *
     * <p>Kafka는 {@code app}(조립 지점)에만 있다. 도메인은 봉투({@code EventEnvelope})와 포트만
     * 안다 — 같은 프로세스의 리스너든 브로커든 반영 코드가 같은 이유다. 도메인이 Kafka를
     * 알기 시작하면 전송을 바꿀 때 도메인을 고쳐야 한다.
     */
    @ArchTest
    static final ArchRule 도메인과_공통_모듈은_Kafka를_모른다 =
            noClasses().that().resideInAnyPackage("com.madp.domain..", "com.madp.common..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "org.apache.kafka..", "org.springframework.kafka..")
                    .because("전송은 app이 조립한다. 도메인은 봉투와 포트만 안다");

    /**
     * 8. master 서비스는 다른 도메인을 모른다 (MSA ④).
     *
     * <p>master 서비스 프로세스에는 master 모듈과 공통 모듈만 뜬다. 진입점 패키지가 demand ·
     * production · scm을 참조하면 그 프로세스는 부팅 중에 없는 빈을 찾다 죽는다.
     */
    @ArchTest
    static final ArchRule master_서비스는_다른_도메인을_모른다 =
            noClasses().that().resideInAPackage("com.madp.masterservice..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "com.madp.domain.demand..", "com.madp.domain.production..",
                            "com.madp.domain.scm..")
                    .because("master 서비스 프로세스에는 master와 공통 모듈만 있다");

    /**
     * 규칙이 실제로 클래스를 보고 있는지 확인한다.
     *
     * <p>패키지 경로를 잘못 적으면 ArchUnit은 <b>0개를 검사하고 통과</b>한다.
     * 전부 초록인데 아무것도 지켜지지 않는 상태가 가장 위험하다.
     */
    @Test
    @DisplayName("규칙이 검사 대상을 실제로 잡고 있다")
    void rulesActuallyCoverClasses() {
        JavaClasses classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.madp");

        org.assertj.core.api.Assertions.assertThat(classes)
                .as("com.madp 아래 클래스를 하나도 못 찾았다면 패키지 경로가 틀린 것이다")
                .isNotEmpty();
        org.assertj.core.api.Assertions.assertThat(
                        classes.stream().filter(c -> c.getPackageName().startsWith("com.madp.domain")).count())
                .as("도메인 클래스를 찾지 못했다")
                .isPositive();
        org.assertj.core.api.Assertions.assertThat(
                        classes.stream().filter(c -> c.getPackageName().startsWith("com.madp.common.api")).count())
                .as("common-api 클래스를 찾지 못했다")
                .isPositive();
    }
}
