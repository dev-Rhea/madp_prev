package com.madp.common.jpa;

import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Redis 캐시 설정.
 *
 * <p><b>캐시별로 TTL을 다르게 준다.</b> 하나의 전역 TTL로 묶으면 캘린더(24h)와
 * 위험도(10m)가 같은 수명을 갖게 되어, 둘 중 하나는 반드시 잘못된 값이 된다.
 * TTL 표는 {@link CacheNames#ttls()}에 있다.
 *
 * <p><b>Jackson 3 직렬화기를 쓴다.</b> {@code GenericJackson2JsonRedisSerializer}는
 * Spring Data Redis 4에서 제거 예정이고, 그것을 쓰면 Jackson 3을 쓰는 애플리케이션에
 * Jackson 2까지 함께 올려야 한다. 두 버전을 동시에 두면 어느 쪽 설정이 적용되는지
 * 추적하기 어려워진다.
 *
 * <p><b>애플리케이션 ObjectMapper를 주입받는다.</b> 직렬화기 전용 매퍼를 새로 만들면
 * 날짜 포맷 같은 전역 설정이 캐시에만 다르게 적용되어, 캐시 적중 여부에 따라 응답이
 * 달라지는 상황이 생긴다.
 *
 * <p><b>키에 기본 접두사를 쓰지 않는다.</b> 캐시 이름 자체가 이미 {@code master:calendar}
 * 형태의 네임스페이스라, 기본 접두사까지 붙으면 이름이 두 번 들어간다.
 *
 * <p><b>null을 캐싱하지 않는다.</b> 조회 실패를 캐싱하면 데이터가 들어온 뒤에도
 * TTL이 지날 때까지 계속 비어 보인다.
 */
@Configuration
@EnableCaching
@ConditionalOnClass(RedisConnectionFactory.class)
public class RedisCacheConfig {

    private static final Duration DEFAULT_TTL = Duration.ofMinutes(10);

    /*
     * 통계를 켜는 이유
     * ─────────────
     * enableStatistics()가 없으면 RedisCacheManager는 조회 횟수를 세지 않는다.
     * Actuator의 cache.gets 메트릭이 hit/miss 구분 없이 0으로만 나오므로
     * 히트율을 측정할 방법 자체가 없다.
     *
     * 비용은 캐시당 메모리 카운터 몇 개다. 캐싱이 효과가 있다고 주장하려면 근거가
     * 있어야 하고, 그 근거를 만드는 값으로는 싸다.
     */

    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory,
                                          ObjectMapper objectMapper) {
        RedisCacheConfiguration defaults = baseConfig(DEFAULT_TTL, objectMapper);

        Map<String, RedisCacheConfiguration> perCache = CacheNames.ttls().entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> baseConfig(entry.getValue(), objectMapper)));

        return RedisCacheManager.builder(connectionFactory)
                .cacheDefaults(defaults)
                // 캐시를 시작 시점에 만들어 둔다. 지연 생성하면 Micrometer가 startup에
                // 바인딩할 대상을 찾지 못해 히트율 메트릭이 아예 나오지 않는다
                .withInitialCacheConfigurations(perCache)
                .enableStatistics()
                .build();
    }

    private static RedisCacheConfiguration baseConfig(Duration ttl, ObjectMapper objectMapper) {
        return RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(ttl)
                .disableCachingNullValues()
                .computePrefixWith(cacheName -> cacheName + ":")
                .serializeKeysWith(RedisSerializationContext.SerializationPair
                        .fromSerializer(new StringRedisSerializer()))
                .serializeValuesWith(RedisSerializationContext.SerializationPair
                        .fromSerializer(new GenericJacksonJsonRedisSerializer(objectMapper)));
    }
}
