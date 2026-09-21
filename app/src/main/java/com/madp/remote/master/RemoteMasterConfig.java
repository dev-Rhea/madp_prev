package com.madp.remote.master;

import com.madp.RemoteMasterExcludeFilter;
import com.madp.common.api.CalendarQueryPort;
import com.madp.common.api.ItemQueryPort;
import com.madp.common.api.LineQueryPort;
import com.madp.common.api.MasterSnapshotPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.orm.jpa.persistenceunit.ManagedClassNameFilter;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * master가 별도 프로세스일 때 모놀리식이 쓰는 master 포트 구현 (MSA ④).
 *
 * <p>{@code madp.master.remote=true}이면 master 모듈이 스캔에서 빠지고
 * ({@code RemoteMasterExcludeFilter}) 여기서 만든 HTTP 클라이언트가 같은 포트를 채운다.
 * demand · production · scm의 코드는 바뀌지 않는다 — 8월에 포트를 둔 이유가 여기서 회수된다.
 *
 * <h2>BOM 포트는 없다</h2>
 * {@code BomQueryPort}를 쓰는 곳은 scm뿐이고, scm은 Read-Model을 읽는다. 33만 행을 HTTP로
 * 옮기는 구현은 만들지 않았다 — master가 떨어져 있을 때 scm이 master 없이 돌아야 한다는
 * 것이 Read-Model을 먼저 만든 이유다. 그래서 이 모드에서는
 * {@code madp.scm.read-model.enabled=true}가 필수이고, 아니면 부팅이 멈춘다
 * ({@code ScmUpstreamDataConfig}).
 *
 * <h2>타임아웃</h2>
 * 기본값은 무한이다. master가 멈추면 호출하는 요청 스레드가 전부 묶인다. 짧게 끊고
 * 실패를 그대로 올린다 — 재시도는 멱등한 조회라도 여기서 하지 않는다. 호출자의 요청이
 * 이미 사용자를 기다리게 하고 있다.
 */
@Configuration
@ConditionalOnProperty(name = "madp.master.remote", havingValue = "true")
public class RemoteMasterConfig {

    private static final Logger log = LoggerFactory.getLogger(RemoteMasterConfig.class);

    @Bean
    public RestClient masterRestClient(
            @Value("${madp.master.base-url}") String baseUrl,
            @Value("${madp.master.connect-timeout-ms:1000}") int connectTimeoutMs,
            @Value("${madp.master.read-timeout-ms:5000}") int readTimeoutMs) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));

        log.info("master is remote: {}", baseUrl);
        return RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    @Bean
    public ItemQueryPort remoteItemQueryPort(RestClient masterRestClient) {
        return new RemoteMasterAdapters.Items(masterRestClient);
    }

    @Bean
    public LineQueryPort remoteLineQueryPort(RestClient masterRestClient) {
        return new RemoteMasterAdapters.Lines(masterRestClient);
    }

    @Bean
    public CalendarQueryPort remoteCalendarQueryPort(RestClient masterRestClient) {
        return new RemoteMasterAdapters.Calendars(masterRestClient);
    }

    /**
     * master 엔티티를 이 프로세스의 JPA에서 뺀다. master_db의 주인은 master-service이고
     * 이쪽 DB의 master_db는 읽지 않는 빈 껍데기다. 엔티티가 남아 있으면 스키마 검증이 그
     * 껍데기에 기대고, 누군가 저장소를 주입받으면 조용히 빈 테이블을 읽는다.
     * 저장소 인터페이스는 {@code MadpApplication}의 스캔 필터가 뺀다.
     */
    @Bean
    public ManagedClassNameFilter remoteMasterEntityFilter() {
        return className -> !className.startsWith(RemoteMasterExcludeFilter.MASTER_PACKAGE);
    }

    @Bean
    public MasterSnapshotPort remoteMasterSnapshotPort(RestClient masterRestClient) {
        return new RemoteMasterAdapters.Snapshots(masterRestClient);
    }
}
