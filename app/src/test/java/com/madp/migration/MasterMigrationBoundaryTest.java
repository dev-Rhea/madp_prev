package com.madp.migration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * master_db를 바꾸는 마이그레이션은 {@code db/master}에만 둔다.
 *
 * <p>master-service는 자기 DB에 {@code db/master}만 돌린다. 모놀리식 이력(db/migration)에
 * master_db 변경을 넣으면 모놀리식에만 적용되고 master-service DB에는 영영 들어가지 않는다 —
 * 두 곳의 스키마가 조용히 갈라진다. V12까지는 분리 전에 들어간 것이라 예외다
 * ({@code db/master/V1}이 그 결과를 그대로 담았다).
 */
@DisplayName("마이그레이션 경계 — master_db는 db/master에만")
class MasterMigrationBoundaryTest {

    /** 이 버전까지의 master_db 변경은 db/master/V1에 모였다. */
    private static final int LAST_SHARED_VERSION = 12;

    private static final Pattern VERSION = Pattern.compile("V(\\d+)__.*\\.sql");
    private static final Pattern MASTER_DB = Pattern.compile("(?i)\\bmaster_db\\b");

    @Test
    @DisplayName("★ V12 뒤의 모놀리식 마이그레이션은 master_db를 건드리지 않는다")
    void monolithMigrationsLeaveMasterAlone() throws IOException {
        List<String> offenders = new ArrayList<>();
        int checked = 0;
        for (Resource resource : resources("classpath*:db/migration/*.sql")) {
            Matcher m = VERSION.matcher(resource.getFilename());
            if (!m.matches()) {
                continue;
            }
            checked++;
            if (Integer.parseInt(m.group(1)) > LAST_SHARED_VERSION
                    && MASTER_DB.matcher(withoutComments(resource)).find()) {
                offenders.add(resource.getFilename());
            }
        }

        assertThat(checked).as("모놀리식 마이그레이션을 찾지 못했다 — 경로가 바뀌었나")
                .isGreaterThanOrEqualTo(LAST_SHARED_VERSION);
        assertThat(offenders).as("db/master로 옮긴다").isEmpty();
    }

    @Test
    @DisplayName("db/master는 master_db 밖을 건드리지 않는다")
    void masterMigrationsStayInMasterSchema() throws IOException {
        Pattern otherSchema = Pattern.compile("(?i)\\b(demand|production|scm)_db\\b");
        Resource[] masters = resources("classpath*:db/master/*.sql");

        assertThat(masters).isNotEmpty();
        for (Resource resource : masters) {
            assertThat(otherSchema.matcher(withoutComments(resource)).find())
                    .as(resource.getFilename()).isFalse();
        }
    }

    private static Resource[] resources(String pattern) throws IOException {
        return new PathMatchingResourcePatternResolver().getResources(pattern);
    }

    /** 주석에 적은 스키마 이름("master_db와 같다")은 변경이 아니다. */
    private static String withoutComments(Resource resource) throws IOException {
        return resource.getContentAsString(StandardCharsets.UTF_8).replaceAll("--[^\\n]*", "");
    }
}
