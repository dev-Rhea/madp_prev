package com.madp.common.web.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * 요청마다 traceId를 발급해 MDC에 심는다.
 *
 * <p>로그 한 줄만 보고는 어느 요청의 것인지 알 수 없다. traceId가 있어야 장애가 났을 때
 * 그 요청이 지나간 로그를 한 번에 모을 수 있다. logback 패턴의 {@code %X{traceId}}가
 * 여기서 심은 값을 읽는다.
 *
 * <p><b>클라이언트가 보낸 값을 우선 쓴다.</b> 프론트엔드나 게이트웨이가 이미 발급했다면
 * 그 값을 이어받아야 경계를 넘어 추적이 이어진다. 9월에 Gateway가 들어오면 여기가
 * 전파 지점이 된다.
 *
 * <p><b>반드시 finally에서 지운다.</b> 톰캣은 스레드를 재사용하므로, 정리하지 않으면
 * 다음 요청이 이전 요청의 traceId를 달고 로그를 남긴다. 추적이 조용히 틀어지는 사고다.
 */
public class TraceIdFilter extends OncePerRequestFilter {

    public static final String MDC_KEY = "traceId";
    public static final String DEFAULT_HEADER = "X-Trace-Id";
    public static final int DEFAULT_LENGTH = 8;

    private final String headerName;
    private final int length;

    public TraceIdFilter() {
        this(DEFAULT_HEADER, DEFAULT_LENGTH);
    }

    /**
     * @param headerName {@code madp.web.trace-id-header}
     * @param length     {@code madp.web.trace-id-length}
     */
    public TraceIdFilter(String headerName, int length) {
        if (length < 1 || length > 32) {
            throw new IllegalArgumentException("length must be between 1 and 32: " + length);
        }
        this.headerName = headerName;
        this.length = length;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String traceId = resolve(request.getHeader(headerName));
        MDC.put(MDC_KEY, traceId);
        response.setHeader(headerName, traceId);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    /** 들어온 값이 쓸 만하면 그대로, 아니면 새로 발급한다. */
    String resolve(String incoming) {
        if (incoming != null && !incoming.isBlank()) {
            String trimmed = incoming.trim();
            return trimmed.length() <= 64 ? trimmed : trimmed.substring(0, 64);
        }
        return generate();
    }

    String generate() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, length);
    }
}
