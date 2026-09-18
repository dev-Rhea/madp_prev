package com.madp;

import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.core.type.filter.TypeFilter;

/**
 * 모놀리식의 컴포넌트 스캔에서 빼는 것.
 *
 * <ul>
 *   <li>{@code com.madp.masterservice} — 항상. master 서비스의 진입점과 인프라다. 모놀리식이
 *       스캔하면 Kafka producer와 릴레이가 함께 뜬다</li>
 *   <li>{@code com.madp.domain.master} — {@code madp.master.remote=true}일 때. master가 별도
 *       프로세스로 떠 있으니 이쪽에서는 포트 구현을 HTTP 클라이언트로 대신한다
 *       ({@code RemoteMasterConfig})</li>
 * </ul>
 *
 * <p>스캔 필터는 빈 정의 이전에 만들어지므로 {@code @ConditionalOnProperty}를 쓸 수 없다.
 * {@link EnvironmentAware}로 설정을 직접 읽는다 — 컴포넌트 스캔이 필터를 만들 때 넣어 준다.
 *
 * <p><b>JPA 엔티티와 Spring Data 저장소 인터페이스는 남는다.</b> 테이블이 같은 DB에 있어
 * 검증은 통과하고, 그것을 쓰는 어댑터·서비스가 전부 빠져 호출되지 않는다. DB를 나눌 때
 * 엔티티 스캔 범위도 나눈다.
 */
public class RemoteMasterExcludeFilter implements TypeFilter, EnvironmentAware {

    static final String REMOTE_PROPERTY = "madp.master.remote";

    private boolean masterRemote;

    @Override
    public void setEnvironment(Environment environment) {
        this.masterRemote = environment.getProperty(REMOTE_PROPERTY, Boolean.class, false);
    }

    @Override
    public boolean match(MetadataReader reader, MetadataReaderFactory factory) {
        String className = reader.getClassMetadata().getClassName();
        if (className.startsWith("com.madp.masterservice.")) {
            return true;
        }
        return masterRemote && className.startsWith("com.madp.domain.master.");
    }
}
