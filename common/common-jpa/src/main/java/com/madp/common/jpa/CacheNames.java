package com.madp.common.jpa;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Redis 캐시 이름과 TTL. ERD 문서 PART 4의 키 설계 표와 1:1로 대응한다.
 *
 * <p><b>TTL을 한 곳에 모으는 이유</b> — 캐시 이름은 서비스 코드에 흩어지고 TTL은 설정에
 * 흩어지면, 어떤 캐시가 얼마나 사는지 알려면 두 곳을 뒤져야 한다. 여기 하나만 보면 된다.
 *
 * <p>TTL 근거
 * <ul>
 *   <li>캘린더 24h — 거의 안 바뀐다. 바뀌면 등록 API가 즉시 무효화한다</li>
 *   <li>품목 1h — 기준정보 수정이 간헐적으로 있다</li>
 *   <li>생산순서 30m — 배치가 하루 한 번 갱신하지만 상태 변경이 수시로 일어난다</li>
 *   <li>위험도 10m — MRP 결과 파생값이라 가장 자주 바뀐다</li>
 * </ul>
 */
public final class CacheNames {

    public static final String CALENDAR = "master:calendar";
    public static final String ITEM = "master:item";
    public static final String PRODUCTION_ORDERS = "production:orders";
    public static final String SUPPLY_RISK = "scm:risk";

    private CacheNames() {
    }

    /** 캐시 이름 → TTL. 여기 없는 캐시는 기본 TTL을 따른다. */
    public static Map<String, Duration> ttls() {
        Map<String, Duration> ttls = new LinkedHashMap<>();
        ttls.put(CALENDAR, Duration.ofHours(24));
        ttls.put(ITEM, Duration.ofHours(1));
        ttls.put(PRODUCTION_ORDERS, Duration.ofMinutes(30));
        ttls.put(SUPPLY_RISK, Duration.ofMinutes(10));
        return Map.copyOf(ttls);
    }
}
