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
 * <p>Spring Data 저장소 스캔에도 같은 필터를 건다({@code MadpApplication}). 엔티티는
 * {@code RemoteMasterConfig}의 {@code ManagedClassNameFilter}가 뺀다. master가 자기 DB를
 * 가진 뒤로 이쪽 DB의 master_db는 읽지 않는 빈 껍데기라, 엔티티나 저장소가 남아 있으면
 * 조용히 빈 테이블에 붙는다.
 */
public class RemoteMasterExcludeFilter implements TypeFilter, EnvironmentAware {

    static final String REMOTE_PROPERTY = "madp.master.remote";

    /** master 모듈의 패키지. master가 원격이면 이 아래는 이 프로세스에 없다. */
    public static final String MASTER_PACKAGE = "com.madp.domain.master.";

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
        return masterRemote && className.startsWith(MASTER_PACKAGE);
    }
}
