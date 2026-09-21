# MSA ④ — master 서비스 분리

master만 별도 프로세스로 뗐다. demand · production · scm은 모놀리식에 남긴다 — 하나를 떼어
**비용과 효과를 잰 뒤** 다음을 정한다. 이 문서의 숫자는 전부 2026-09-18 로컬 실측이다.

## 구성

```
 master-service (:8081)                         모놀리식 (:8080, madp.master.remote=true)
 ┌──────────────────────────┐                   ┌─────────────────────────────────────┐
 │ master 모듈 + common      │  HTTP /internal   │ demand · production                 │
 │  └ outbox_event ─ 릴레이 ─┼──── Kafka ───────▶│  └ 품목·라인·캘린더 ← HTTP 클라이언트 │
 │    (500ms 폴링)           │  master.*         │ scm                                 │
 └──────────────────────────┘                   │  └ Read-Model ← Kafka 소비자         │
                                                └─────────────────────────────────────┘
```

| 무엇이 | 어떻게 | 어디에 |
|---|---|---|
| master 프로세스 | 같은 코드, 다른 진입점 — master와 공통 모듈만 스캔 | `app/.../masterservice/MasterServiceApplication` |
| 모놀리식에서 master 빼기 | 스캔 제외 필터 (`madp.master.remote=true`) | `RemoteMasterExcludeFilter` |
| demand · production의 master 조회 | 포트 구현을 HTTP 클라이언트로 교체 | `remote/master/RemoteMasterAdapters` |
| scm의 master 조회 | MSA ③ Read-Model. Kafka로 채운다 | `remote/master/MasterEventConsumer` |
| 이벤트 발행 | 아웃박스 릴레이 → Kafka (최소 한 번, `acks=all`, 멱등 producer) | `common-jpa/.../OutboxRelay` |

**도메인 코드는 한 줄도 바뀌지 않았다.** 포트 구현과 스캔 범위만 바뀐다. Kafka·HTTP는 전부
`app`(조립 지점)에 있고, ArchUnit 규칙 7·8이 그것을 강제한다.

## 띄우기

```bash
# Kafka (wurstmeister, ZooKeeper) — 호스트 59092
docker network create madp-kafka-net
docker run -d --name madp-zookeeper --network madp-kafka-net wurstmeister/zookeeper
docker run -d --name madp-kafka --network madp-kafka-net -p 59092:59092 \
  -e KAFKA_ZOOKEEPER_CONNECT=madp-zookeeper:2181 \
  -e KAFKA_LISTENERS=INTERNAL://0.0.0.0:9092,EXTERNAL://0.0.0.0:59092 \
  -e KAFKA_ADVERTISED_LISTENERS=INTERNAL://madp-kafka:9092,EXTERNAL://localhost:59092 \
  -e KAFKA_LISTENER_SECURITY_PROTOCOL_MAP=INTERNAL:PLAINTEXT,EXTERNAL:PLAINTEXT \
  -e KAFKA_INTER_BROKER_LISTENER_NAME=INTERNAL \
  -e KAFKA_AUTO_CREATE_TOPICS_ENABLE=false \
  wurstmeister/kafka

# master-service — 토픽 4개를 만들고 릴레이를 돌린다
java -cp <클래스패스> com.madp.masterservice.MasterServiceApplication \
  --madp.kafka.bootstrap-servers=localhost:59092

# 모놀리식 — master 없이
java -cp <클래스패스> com.madp.MadpApplication \
  --madp.master.remote=true --madp.master.base-url=http://localhost:8081 \
  --madp.scm.read-model.enabled=true --madp.kafka.bootstrap-servers=localhost:59092

# 첫 적재와 확인
curl -X POST localhost:8080/api/v1/scm/read-model/resync
curl localhost:8080/api/v1/scm/read-model/reconcile     # inSync: true
```

`madp.master.remote=true`에서는 `madp.scm.read-model.enabled=true`가 필수다. BOM을 HTTP로
옮기는 구현은 두지 않았고, 꺼져 있으면 부팅이 멈춘다.

## 확인한 것 (데모 DB)

| 시나리오 | 결과 |
|---|---|
| 두 프로세스 기동 | 각자 자기 API만 있다. master-service에 `/api/v1/demand-plans` 404, 모놀리식에 `/api/v1/items` 404 |
| 재동기화 → 대조 | master 스냅샷이 Kafka를 거쳐 2초 안에 Read-Model에 도착, 4종 모두 `inSync` |
| 데모 전 구간 (모놀리식) | 수요계획(품목 HTTP) → 월 분배(캘린더 HTTP) → 계획 등록(라인 HTTP) → 확정 → 자동 MRP(Read-Model) BOLT-M8 924 / 332 → 생산순서 11 → 3. **분리 전과 같은 숫자** |
| master에서 품목 수정 | 모놀리식 Read-Model 반영까지 **약 1.2초** (릴레이 폴링 500ms + 소비) |
| master에서 BOM 등록 | Kafka로 `master.bom.changed` → 모놀리식 LLC dirty 표시, `rm_bom` 교체 |
| 모놀리식이 꺼진 동안 master 변경 | 재기동 뒤 커밋된 오프셋부터 따라잡음. 강제 종료 직후 재기동 기준 반영까지 17초(부팅 13초 포함) |

### master가 꺼졌을 때

| 기능 | 결과 | 이유 |
|---|---|---|
| **MRP 실행 · 결과 · Pegging · 위험도** | **정상** | scm은 Read-Model만 읽는다 — MSA ③을 먼저 한 이유 |
| 수요계획 등록, 생산계획 등록, 생산순서 | **503 `ERR_SYS_003`** (68ms에 실패) | demand · production은 HTTP로 master를 부른다 |
| `/read-model/reconcile` · `/resync` | 503 | master의 요약·재발행이 필요하다 |
| master에서 일어난 변경 | 릴레이가 밀어 두고, master가 돌아오면 이어서 나간다 | 아웃박스가 곧 버퍼다 |

처음에는 이 실패가 500(`ERR_SYS_002`)으로 나왔다. 의존 대상이 없는 것은 이 서비스의 결함이
아니므로 연결 실패·상대의 5xx를 503으로 옮겼다 — 호출자가 다시 시도해도 되는지 알 수 있다.

## 비용

| | 모놀리식(같은 프로세스) | master 분리 | 차이 |
|---|---|---|---|
| 생산순서 생성 (품목 일괄 조회 1회) | 37.8ms | 56.0ms | +18ms |
| 생산계획 등록 (라인 + 캘린더) | 22.1ms | 28.2ms | +6ms |
| master 변경 → scm 반영 | 커밋 직후 (같은 트랜잭션 뒤) | 약 1.2초 | 결과적 일관성 |
| 운영 대상 | 앱 1 | 앱 2 + Kafka + ZooKeeper | |

20회 중간값, 워밍업 5회 뒤. HTTP 클라이언트는 연결 1초·읽기 5초 타임아웃이고 재시도하지 않는다.

## 이 결과로 정한 것 / 다음

- **demand · production의 HTTP 의존이 가용성의 약점이다.** master가 멈추면 계획 등록이 멈춘다.
  production에도 Read-Model을 두면(ERD PART 2의 `rm_item` · `rm_line` · `rm_calendar_day`) 이
  표의 503이 사라진다. 대신 라인 스냅샷 이벤트가 새로 필요하다. 비용은 위 표의 지연이 아니라
  가용성이므로, 다음 분리보다 이쪽이 먼저다. → **했다. 아래 "후속" 참고**
- 릴레이 폴링 500ms가 전파 지연의 대부분이다. 줄이려면 간격이 아니라 CDC(Debezium) 쪽을 본다.
- DLT가 없다. 세 번 재시도 후 넘긴 레코드는 `/reconcile`이 잡고 `/resync`가 메운다.
- 스키마는 아직 한 DB, Flyway도 모놀리식이 돌린다. DB를 나눌 때 엔티티 스캔도 나눈다.

## 후속 — production Read-Model (2026-09-18)

위 결론대로 production에 master Read-Model을 두었다. `madp.production.read-model.enabled=true`면
production이 `production_db.rm_item` · `rm_line` · `rm_calendar_day`를 읽는다.

- master가 라인 생성 때 `master.line.snapshot`을 낸다 (라인에는 버전 컬럼이 없어 스냅샷 시각을 버전으로)
- 같은 master 이벤트를 scm(`madp-scm`)과 production(`madp-production`)이 **각자의 소비자 그룹**으로
  받고, 각자의 `processed_event`로 판정한다. 한 그룹이면 파티션이 둘에게 나뉘어 각자 절반만 받는다
- `/api/v1/production/read-model/{resync,reconcile,status}` — scm과 같은 모양

### master가 꺼졌을 때 (다시)

| 기능 | 이전 | 지금 |
|---|---|---|
| MRP · 결과 · 위험도 | 정상 | 정상 |
| 생산계획 등록 · 확정(→ 자동 MRP) | 503 | **201 / 200** — BOLT-M8 924 / 332 그대로 |
| 월 → 일 분배 | 503 | **200** |
| 생산순서 | 503 | **200** — 12건 · 11 → 3 그대로 |
| 수요계획 등록 | 503 | 503 → **201** — demand Read-Model을 붙인 뒤 (아래) |

### 지연

| | 같은 프로세스 | master HTTP | production Read-Model |
|---|---|---|---|
| 생산순서 생성 | 37.8ms | 56.0ms | **26.6ms** |
| 생산계획 등록 | 22.1ms | 28.2ms | **17.8ms** |

같은 프로세스보다도 빠르다. 같은 스키마 옆 테이블을 JDBC로 읽는 것이, master 저장소를 거쳐
엔티티를 싣고 DTO로 바꾸는 것보다 가볍다.

### 재구축 (`/resync?rebuild=true`)

리허설 중 production 대조가 품목 10 대 9로 어긋났다. master에서 SQL로 지운 품목(NUT-M8)이
이벤트 없이 사라져, 처음부터 토픽을 읽은 production 소비자 그룹에만 남은 것이다.
**재발행은 원천에 있는 행만 다시 보내므로 이런 고아를 지우지 못한다.** `rebuild=true`는
Read-Model과 처리 기록을 비우고 다시 채운다. 비운 뒤 다시 찰 때까지 읽기는 빈 결과를 본다 —
대조가 고아를 잡았을 때만 쓰는 운영 작업이다. scm과 production 둘 다에 있다.

## 후속 2 — demand Read-Model (2026-09-21)

master가 꺼졌을 때 마지막으로 남아 있던 503이다. demand가 master에 묻는 것은 "이 품목이
있는가" 하나뿐이라 `demand_db.rm_item`과 `processed_event`만 추가했다(V12). 소비자 그룹은
`madp-demand`로 또 따로 둔다.

- master를 끈 채 수요계획 등록 **201**. 없는 품목은 여전히 **ERR_SC_001(404)** —
  검증이 Read-Model에서 그대로 동작한다
- `/api/v1/demand/read-model/{resync,reconcile,status}` 추가
- 컬럼을 품목 전체로 둔 이유는 대조다. master·scm·production과 체크섬 식이 같아야 네 곳을
  비교할 수 있다. 지금 읽는 것은 `item_id`와 `is_deleted`뿐이다

**이제 master를 꺼도 모놀리식의 쓰기 경로가 멈추지 않는다.** 남은 의존은 운영 API 둘뿐이다 —
`/resync`는 master의 재발행이, `/reconcile`은 master의 요약이 필요하다.

리허설에서 demand 대조가 품목 10 대 9로 어긋났다. 위 "재구축"과 같은 원인(SQL로 지운 품목이
토픽 이력에 남아 있고, demand의 새 소비자 그룹이 그것을 처음부터 다시 읽었다)이고,
`?rebuild=true`로 셋 다 일치시켰다.

## 하지 않은 것

- **별도 Gradle 모듈** — 이 환경에 빌드 파일이 없다. 진입점만 나눴고, 모듈로 옮길 때 바뀌는
  것은 `masterservice` 패키지의 위치뿐이다.
- **compose · Dockerfile** — 같은 bootJar에서 진입점을 고르려면 `PropertiesLauncher`가 필요하다.
  빌드 파일과 함께 확인해야 해 손대지 않았다.
- **게이트웨이** — 클라이언트는 master API(:8081)와 나머지(:8080)를 따로 부른다.
