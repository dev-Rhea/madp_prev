package com.madp.config;

import com.madp.domain.master.domain.entity.Plant;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * 시계.
 *
 * <p>서비스 열 곳이 {@link Clock}을 생성자로 받는데 이 빈이 없어 앱이 뜨지 않았다.
 * 단위 테스트는 전부 {@code Clock.fixed(...)}를 직접 넣으므로 컨텍스트를 띄우기
 * 전까지는 드러나지 않는다.
 *
 * <h2>시간대를 명시하는 이유</h2>
 * {@code Instant.now(clock)}은 시간대와 무관하지만 {@code LocalDate.now(clock)}은
 * 아니다. 공급 위험도의 "발주일 &lt; 오늘", BOM 유효일, 야간 순서 생성의 대상일이
 * 전부 후자다. {@code Clock.systemUTC()}를 주면 한국 시간 00시~09시 사이에
 * <b>"오늘"이 어제가 된다</b> — 새벽 2시 배치가 정확히 그 구간에 돈다.
 *
 * <p>{@code systemDefaultZone()}도 쓰지 않는다. 서버·컨테이너의 기본 시간대는 대개
 * UTC이고, 그러면 같은 코드가 개발 PC에서는 맞고 배포하면 틀린다.
 *
 * <p>{@link Plant#DEFAULT_TIMEZONE}을 따른다. 단일 공장 동안은 이것이 곧 업무
 * 기준 시간대다. 다공장으로 가면 "오늘"은 공장마다 달라지므로 그때는 시계 하나가
 * 아니라 {@link Plant#zoneId()}를 계산 지점에 넘겨야 한다.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.system(ZoneId.of(Plant.DEFAULT_TIMEZONE));
    }
}
