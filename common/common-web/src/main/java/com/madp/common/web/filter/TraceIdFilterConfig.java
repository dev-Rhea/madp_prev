package com.madp.common.web.filter;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * {@link TraceIdFilter} 등록.
 *
 * <p><b>이 설정이 없어서 필터는 한 번도 돌지 않았다.</b> 클래스에 {@code @Component}가 없고
 * 등록하는 곳도 없었다. 응답에 {@code X-Trace-Id}가 붙지 않았고, 아웃박스에 이벤트를 쓰면서
 * {@code trace_id}가 전부 비어 있는 것을 보고서야 드러났다.
 *
 * <p><b>가장 먼저 돈다.</b> 뒤에 오는 필터가 남기는 로그에도 추적 ID가 있어야 한다.
 *
 * <p>헤더 이름과 길이는 필터 javadoc이 이미 가리키던 {@code madp.web.trace-id-header} ·
 * {@code madp.web.trace-id-length}에서 읽고, 없으면 필터의 기본값을 쓴다.
 */
@Configuration
public class TraceIdFilterConfig {

    @Bean
    public FilterRegistrationBean<TraceIdFilter> traceIdFilter(
            @Value("${madp.web.trace-id-header:" + TraceIdFilter.DEFAULT_HEADER + "}") String header,
            @Value("${madp.web.trace-id-length:" + TraceIdFilter.DEFAULT_LENGTH + "}") int length) {

        FilterRegistrationBean<TraceIdFilter> registration =
                new FilterRegistrationBean<>(new TraceIdFilter(header, length));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.addUrlPatterns("/*");
        return registration;
    }
}
