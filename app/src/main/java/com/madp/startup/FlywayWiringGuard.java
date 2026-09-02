package com.madp.startup;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.ClassUtils;

import java.util.Optional;

/**
 * {@link FlywayWiringCheck}를 부팅 시점에 돌린다. 문제가 있으면 기동을 멈춘다.
 *
 * <h2>왜 경고가 아니라 중단인가</h2>
 * 마이그레이션이 안 돈 상태로 뜨면 뒤따르는 모든 것이 거짓이 된다 — 스키마가 없으니
 * 검증이 엉뚱한 곳에서 죽고, 운 나쁘게 통과하면 <b>빈 DB에 붙은 채로 서비스가 뜬다.</b>
 * 경고 로그는 그 사이에 묻힌다.
 *
 * <p>기동 실패는 시끄럽지만 정확하다. 이 검사가 걸리는 상황은 전부 사람이 고쳐야 하는
 * 배선 문제이고, 앱이 할 수 있는 일이 없다.
 *
 * <h2>왜 @ConditionalOnClass를 안 쓰는가</h2>
 * 그 애너테이션은 클래스가 <b>있을 때</b> 켜는 장치다. 여기서 잡아야 할 것은 정확히
 * 그 반대 — <b>없을 때</b>다. 조건부로 두면 필요한 순간에 이 가드가 사라진다.
 */
@Configuration(proxyBeanMethods = false)
public class FlywayWiringGuard implements InitializingBean {

    private final ListableBeanFactory beanFactory;
    private final boolean flywayEnabled;

    public FlywayWiringGuard(ListableBeanFactory beanFactory,
                             @Value("${spring.flyway.enabled:true}") boolean flywayEnabled) {
        this.beanFactory = beanFactory;
        this.flywayEnabled = flywayEnabled;
    }

    @Override
    public void afterPropertiesSet() {
        Optional<String> problem = FlywayWiringCheck.diagnose(
                flywayEnabled, this::isClassPresent, isFlywayBeanPresent());

        problem.ifPresent(message -> {
            throw new IllegalStateException(message);
        });
    }

    private boolean isClassPresent(String className) {
        return ClassUtils.isPresent(className, getClass().getClassLoader());
    }

    /**
     * 타입이 아니라 이름으로 찾는다. Flyway 클래스가 없을 수도 있는데 타입으로 조회하면
     * 그 자체가 {@code NoClassDefFoundError}를 낸다 — 알려주려던 상황에서 죽는 셈이다.
     *
     * <p>{@code FlywayAutoConfiguration}이 만드는 빈 이름은 {@code flyway}로 고정돼 있다.
     */
    private boolean isFlywayBeanPresent() {
        return beanFactory.containsBean("flyway");
    }
}
