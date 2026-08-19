package com.madp.common.jpa;

import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Querydsl 공통 설정.
 *
 * <p>동적 조회는 전부 {@link JPAQueryFactory}를 주입받아 쓴다. 모듈마다 팩토리를 새로
 * 만들면 {@code EntityManager} 수명 관리가 갈라지므로 여기서 한 번만 정의한다.
 *
 * <p><b>{@code @PersistenceContext}로 받는 이유</b> — 생성자 주입으로 EntityManager를
 * 직접 받으면 프록시가 아닌 실제 인스턴스가 들어와 트랜잭션마다 교체되지 않는다.
 * 이 애너테이션이 스레드 바인딩된 프록시를 넣어준다.
 *
 * <p><b>빌드 주의</b> — {@code querydsl-jpa}는 {@code :jakarta} 분류자를 반드시 붙여야 한다.
 * 빠뜨리면 컴파일은 통과하는데 Q클래스가 생성되지 않는다. Boot 3.x 이후 가장 흔한 함정이다.
 */
@Configuration
public class QuerydslConfig {

    @PersistenceContext
    private EntityManager entityManager;

    @Bean
    public JPAQueryFactory jpaQueryFactory() {
        return new JPAQueryFactory(entityManager);
    }
}
