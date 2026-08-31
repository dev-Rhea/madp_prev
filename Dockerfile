# MADP 애플리케이션 이미지.
#
# ── 검증 상태 ─────────────────────────────────────────────────────────────
# 이 저장소에는 Gradle 빌드 파일이 없다(별도 환경에 있다). 따라서 **이 Dockerfile은
# 여기서 빌드해 보지 않았다.** 빌드 파일이 합류한 뒤 확인해야 한다.
#
# 검증되지 않았다는 사실을 적어 두는 이유는, 돌려보지 않은 것을 돌아가는 것처럼
# 두면 나중에 진짜로 도는 것들까지 못 믿게 되기 때문이다.

# ── 1단계: 빌드 ──────────────────────────────────────────────────────────
FROM eclipse-temurin:21-jdk AS builder

WORKDIR /build

# 의존성 레이어를 먼저 굳힌다. 소스만 바뀌었을 때 의존성을 다시 받지 않게 하려는
# 것인데, 이게 없으면 한 줄 고칠 때마다 전체 다운로드가 반복된다
COPY gradlew ./
COPY gradle gradle
COPY settings.gradle* build.gradle* gradle.properties* ./
COPY common/*/build.gradle* common/
COPY domain/*/build.gradle* domain/
COPY app/build.gradle* app/

RUN chmod +x gradlew && ./gradlew dependencies --no-daemon || true

COPY . .

# 테스트는 CI에서 이미 돌았다. 이미지 빌드에서 또 돌리면 배포가 느려질 뿐이고,
# 실패해도 그 시점에는 이미 늦다
RUN ./gradlew :app:bootJar --no-daemon -x test

# ── 2단계: 실행 ──────────────────────────────────────────────────────────
# JDK가 아니라 JRE다. 컴파일러와 개발 도구는 런타임에 필요 없고,
# 이미지에 남으면 공격 표면만 넓힌다
FROM eclipse-temurin:21-jre

# root로 돌리지 않는다. 컨테이너가 뚫렸을 때 할 수 있는 일을 좁힌다
RUN groupadd --system madp && useradd --system --gid madp --create-home madp

WORKDIR /app

COPY --from=builder --chown=madp:madp /build/app/build/libs/*.jar app.jar

USER madp

EXPOSE 8080

# ── JVM 옵션 ─────────────────────────────────────────────────────────────
# MaxRAMPercentage를 쓰는 이유는 컨테이너 메모리 제한이 바뀌어도 따라가기 위해서다.
# -Xmx를 박아 두면 제한을 올렸을 때 힙은 그대로고, 제한을 내리면 OOMKilled가 난다.
#
# 75%로 잡은 것은 나머지를 메타스페이스·스레드 스택·다이렉트 버퍼가 쓰기 때문이다.
# MRP 배치가 결과를 메모리에 들고 있으므로 여유가 필요하다.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+UseG1GC \
    -XX:+ExitOnOutOfMemoryError \
    -Djava.security.egd=file:/dev/./urandom \
    -Duser.timezone=Asia/Seoul"

# ExitOnOutOfMemoryError를 켠 이유 — OOM 이후의 JVM은 살아 있지만 정상이 아니다.
# 배치가 절반만 저장한 채 계속 도는 것보다 죽고 재시작되는 편이 낫다.

# 헬스체크는 actuator를 쓴다. 포트가 열렸는지가 아니라 DB·Redis 연결까지 본다 —
# 포트만 보면 커넥션 풀이 말라붙은 인스턴스에 트래픽이 계속 들어간다
HEALTHCHECK --interval=30s --timeout=3s --start-period=60s --retries=3 \
    CMD curl -fsS http://localhost:8080/actuator/health || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
