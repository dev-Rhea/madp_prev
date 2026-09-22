# MSA ④ — master 서비스 분리

master만 별도 프로세스로 뗐다. demand · production · scm은 모놀리식에 남긴다 — 하나를 떼어
**비용과 효과를 잰 뒤** 다음을 정한다. 이 문서의 숫자는 전부 로컬 실측이다. 따로 날짜가 없으면 2026-09-18에 잰 것이다.

## 구성

```
 master-service (:8081)                         모놀리식 (:8080, madp.master.remote=true)
 ┌──────────────────────────┐                   ┌─────────────────────────────────────┐
 │ master 모듈 + common      │  HTTP /internal   │ demand · production                 │
 │  └ outbox_event ─ 릴레이 ─┼──── Kafka ───────▶│  └ 품목·라인·캘린더 ← HTTP 클라이언트 │
 │    (커밋 직후 + 폴링)     │  master.*         │ scm                                 │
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

# master 전용 DB — 스키마는 master-service가 뜰 때 Flyway(db/master)가 만든다
psql -c "CREATE DATABASE madp_master"

# master-service — 토픽을 만들고 릴레이를 돌린다
MADP_MASTER_DB_URL=jdbc:postgresql://localhost:5432/madp_master \
java -cp <클래스패스> com.madp.masterservice.MasterServiceApplication \
  --madp.kafka.bootstrap-servers=localhost:59092

# 모놀리식 DB에 이미 master 데이터가 있으면 한 번 옮긴다
# (master-service를 한 번 띄워 스키마를 만든 뒤, 둘 다 멈추고)
SOURCE_DB=madp TARGET_DB=madp_master scripts/split-master-db.sh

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
| master에서 품목 수정 | 모놀리식 Read-Model 반영까지 **약 1.2초** (릴레이 폴링 500ms + 소비). API로 한 번 잰 값이다 — 타임스탬프로 30회 다시 재면 평균 281ms, 커밋 직후 깨우기를 붙인 뒤 38ms ("CDC 검토") |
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
| master 변경 → scm 반영 | 커밋 직후 (같은 트랜잭션 뒤) | 평균 38ms · p95 49ms (커밋 직후 깨우기) | 결과적 일관성 |
| 운영 대상 | 앱 1 | 앱 2 + Kafka + ZooKeeper | |

20회 중간값, 워밍업 5회 뒤. HTTP 클라이언트는 연결 1초·읽기 5초 타임아웃이고 재시도하지 않는다.

## 이 결과로 정한 것 / 다음

- **demand · production의 HTTP 의존이 가용성의 약점이다.** master가 멈추면 계획 등록이 멈춘다.
  production에도 Read-Model을 두면(ERD PART 2의 `rm_item` · `rm_line` · `rm_calendar_day`) 이
  표의 503이 사라진다. 대신 라인 스냅샷 이벤트가 새로 필요하다. 비용은 위 표의 지연이 아니라
  가용성이므로, 다음 분리보다 이쪽이 먼저다. → **했다. 아래 "후속" 참고**
- 릴레이 폴링 500ms가 전파 지연의 대부분이다. 줄이려면 간격이 아니라 CDC(Debezium) 쪽을 본다.
  → **검토했다. CDC 대신 커밋 직후 릴레이를 깨운다. 아래 "CDC 검토" 참고**
- DLT가 없다. 세 번 재시도 후 넘긴 레코드는 `/reconcile`이 잡고 `/resync`가 메운다.
  → **DLT를 붙였다. 아래 "후속 3" 참고**
- 스키마는 아직 한 DB, Flyway도 모놀리식이 돌린다. DB를 나눌 때 엔티티 스캔도 나눈다.
  → **master DB를 나눴다. 아래 "후속 4" 참고**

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

## 후속 3 — DLT (2026-09-21)

전에는 세 번 실패한 레코드를 로그에 남기고 넘어갔다. 상태 스냅샷은 `/reconcile`이 잡고
`/resync`가 메우지만, 두 가지가 비어 있었다.

- **`master.bom.changed`는 되살릴 수 없다.** 상태가 아니라 사건이라 재발행 대상이 아니다.
  잃으면 LLC 재계산 표시가 영영 빠지고, 대조로도 보이지 않는다
- **`/resync`에는 master가 필요하다.** 소비자 쪽 문제를 고친 뒤에도 master가 떠 있어야 메울 수 있다

### 실패를 세 갈래로 나눈다

| 실패 | 처리 | 이유 |
|---|---|---|
| 봉투·payload를 읽을 수 없다, 제약 위반 | **바로 DLT** | 몇 번을 다시 해도 같다 |
| DB에 닿지 못한다 | **돌아올 때까지 재시도** (1초 → 최대 30초 간격), DLT로 보내지 않는다 | 장애 동안 들어온 레코드가 전부 DLT로 가면 순서도 깨지고 복구할 것만 늘어난다 |
| 그 밖 | 1초 간격 세 번, 그다음 DLT | 원인을 모른다. 파티션을 오래 세우지 않는다 |

분류는 `DeadLetters.classify` 한 곳에 있다. spring-kafka의 "재시도 안 함" 목록을 따로 두지 않고,
백오프 함수 하나로 세 갈래를 다 표현한다. "바로 DLT"는 재시도 0회다.

### DLT는 소비자 그룹마다 하나

`madp-scm.dlt` · `madp-production.dlt` · `madp-demand.dlt`. 파티션은 1개, 보존 기간은 무기한이다.
같은 master 레코드라도 실패는 그룹마다 따로 난다(한 그룹의 테이블 문제일 수 있다). 원래 토픽별로
모으면 재처리할 때 어느 그룹의 것인지 헤더를 뒤져 가려야 한다. DLT 목적지가 그룹에 따라 달라서
리스너 컨테이너 팩토리도 그룹마다 따로 둔다.

### 재처리 — `/api/v1/ops/dead-letters`

| | |
|---|---|
| `GET /` | 그룹별 남은 건수 |
| `GET /{group}?limit=20` | 남은 레코드: 원래 토픽·오프셋, 예외, 원인, 값 앞부분 |
| `POST /{group}/replay` | 원인을 고친 뒤 다시 반영한다. 첫 실패에서 멈춘다 |
| `POST /{group}/discard?partition=&offset=` | 맨 앞 레코드 하나를 버린다. 맨 앞이 아니면 400 |

- **어디까지 했는지는 Kafka에 둔다.** 그룹 `<그룹>.dlt-replay`의 커밋 오프셋 뒤가 남은 것이다.
  DLT의 레코드는 지우지 않는다
- **원래 토픽에 다시 보내지 않는다.** 세 그룹이 같이 읽는 토픽이라 실패하지 않은 그룹도 또 받는다.
  실패한 그룹의 반영 코드를 직접 부른다. 리스너와 같은 코드다(`MasterConsumerGroups`)
- 그사이 더 새 스냅샷이 반영됐으면 버전 비교에 걸려 `STALE`로 끝난다. 늦게 재처리해도 안전하다
- **master가 없어도 된다.** `/resync`와 다른 점이다

### 확인한 것 (데모 DB, 세 그룹 · master 분리 상태)

| 시나리오 | 결과 |
|---|---|
| 깨진 JSON을 `master.item.snapshot`에 넣음 | 재시도 없이 **세 DLT에 한 건씩**. 원인 `StreamReadException`. replay는 그 레코드에서 멈추고, 맨 앞이 아닌 오프셋을 버리려 하면 400, 맨 앞을 버리면 남은 건수 0 |
| `demand_db.rm_item` 이름을 바꿔 두고 품목 수정 | scm·production은 반영. demand만 1초 간격 세 번 실패하고 `madp-demand.dlt`로 (원인 `BadSqlGrammarException`). **파티션은 멈추지 않았다** |
| 테이블을 되돌리고 replay | `applied: 1`, 품목 이름이 master와 같아지고 demand 대조 `inSync`. 다시 replay하면 0건 |
| PostgreSQL을 43초 멈춘 동안 레코드 도착 | 세 그룹 모두 재시도 간격을 늘려 가며 기다렸다(7→9→13→21초. 백오프에 커넥션 타임아웃 5초가 더해진다). DB가 돌아온 뒤 처리, **DLT 0건, lag 0** |

## CDC 검토 (2026-09-21)

"폴링이 전파 지연의 대부분이니 CDC(Debezium)로 가자"가 위의 다음 할 일이었다. 옮기기 전에
지연이 실제로 어디서 생기는지부터 쟀다.

### 재는 법

품목 하나를 1.0~2.0초 간격(폴링 주기와 어긋나게)으로 30번 고치고, 세 타임스탬프로 구간을 나눴다.

| 구간 | 시작 → 끝 |
|---|---|
| 폴링 대기 | `outbox_event.occurred_at`(master가 쓴 시각) → `published_at`(릴레이가 집은 트랜잭션 시작) |
| 발행 + 소비 | `published_at` → 각 그룹 `processed_event.processed_at`(소비 트랜잭션 시작) |

`occurred_at`만 JVM 시계이고 나머지는 DB 시계다. 폴링 대기가 이론값(0~500ms 균등 → 평균 250)과
맞아 두 시계의 차이는 무시할 만했다.

### 결과 (ms, 세 그룹 같음)

| 릴레이 | 폴링 대기 평균 / p95 | 발행+소비 평균 / p95 | **합계 평균 / p95** |
|---|---|---|---|
| 500ms 폴링 (이전) | 257 / 491 | 24 / 32 | **281 / 515** |
| 100ms 폴링 | 71 / 116 | 28 / 31 | **99 / 148** |
| **커밋 직후 깨우기 + 500ms 폴링** | 11 / 22 | 27 / 33 | **38 / 49** |

- 지연의 **91%가 폴링 대기**였다. Kafka를 거쳐 세 그룹이 반영하는 데는 24~28ms다
- 이전 문서의 "약 1.2초"는 API로 한 번 잰 값이었다. 타임스탬프로 다시 재면 평균 281ms다
- 100ms 폴링의 비용은 쉬는 동안 초당 트랜잭션 9개, 한 번에 0.04ms(부분 인덱스
  `idx_outbox_unpublished`)라 거의 없다. 그래도 커밋 직후 깨우기가 더 빠르고 더 조용하다

### 커밋 직후 깨우기 — 택한 것

아웃박스에 쓰는 것도 master 프로세스 자신이다. `MasterEventPublisher`는 이미 커밋 뒤 같은
봉투를 애플리케이션 이벤트로 낸다(MSA ③에서 같은 프로세스의 소비자에게 넘기려고 만든 것).
master-service가 그것을 `@TransactionalEventListener(AFTER_COMMIT)`로 받아 릴레이를 바로 돌린다.

- **폴링은 그대로 둔다(500ms).** 깨우기는 메모리 안의 신호라 잃을 수 있다: 발행 실패 뒤
  재시도, 신호 직후 종료, SQL로 직접 넣은 행. 전달 보장은 여전히 아웃박스와 폴링이 맡고,
  깨우기는 지연만 줄인다
- **폴링과 깨우기는 같은 잠금을 쓴다.** 두 회차가 겹치면 같은 품목의 순서가 뒤집힐 수 있다.
  인스턴스 사이는 DB 잠금이 막는다(아래 "후속 5")
- **깨우기는 합쳐진다.** 재발행으로 커밋이 몰려도 대기 중인 깨우기는 하나다. 전체 재발행 뒤
  세 Read-Model 대조가 모두 `inSync`, 미발행 0건
- 끄는 스위치: `madp.outbox.relay.kick-on-commit=false`

### CDC를 지금 하지 않는 이유

| | 커밋 직후 깨우기 | Debezium (outbox event router) |
|---|---|---|
| 새 인프라 | 없음 | Kafka Connect + Debezium 커넥터. 이미지 새로 받아야 함 |
| PostgreSQL | 그대로 | `wal_level=logical`(지금 `replica`, 바꾸려면 재시작) + 복제 슬롯 |
| 장애 모드 | 깨우기를 잃어도 폴링이 줍는다 | **커넥터가 멈추면 슬롯이 WAL을 붙잡는다.** 슬롯 지연 감시가 없으면 DB 디스크가 찬다 |
| 메시지 형태 | 지금 봉투 그대로 | router는 payload 컬럼을 값으로 낸다. 소비자가 받는 봉투 JSON과 맞추려면 봉투를 통째로 컬럼에 넣거나 소비자를 바꿔야 한다 |
| 지연 | 평균 38ms | 발행+소비 24~28ms는 CDC도 그대로 남는다. 커넥터에도 대기 주기가 있어 튜닝 없이 0이 되지 않는다. 줄일 수 있는 것은 많아야 10ms 남짓이다 |

**줄일 수 있는 지연이 대부분 사라졌고, 남은 것은 CDC도 없애지 못하는 구간이다.** master 데이터
변경이 38ms 걸리는 것은 업무상 차이가 없다. 운영 부담(커넥터·슬롯 감시)만 늘어난다.

### CDC를 다시 볼 때

- **아웃박스를 거치지 않는 변경을 잡아야 할 때.** NUT-M8처럼 SQL로 직접 지운 행은 아웃박스에
  남지 않는다. 테이블을 직접 읽는 CDC만 잡는다. 다만 그러면 master의 테이블 구조가 곧 소비자와의
  계약이 된다. 아웃박스를 둔 이유가 그것을 피하려는 것이었다
- **쓰는 쪽이 여러 프로세스·여러 언어가 될 때.** 깨우기는 아웃박스를 쓴 프로세스 안에서만 된다.
  master 인스턴스가 여럿이면 각자 자기 커밋만 깨운다. 한 인스턴스가 보내는 동안 다른 인스턴스의
  깨우기는 헛돌고, 그 커밋은 앞 인스턴스의 다음 묶음이나 다음 폴링이 보낸다. 순서는 DB 잠금이
  지키지만(후속 5) 지연이 폴링 쪽으로 돌아간다. 인스턴스가 많아져 그게 문제가 되면 CDC로 간다
- **이벤트량이 폴링 쿼리를 부담스럽게 할 만큼 늘 때.** 지금은 초당 수 건이다

## 후속 4 — master DB 분리 (2026-09-21)

master-service가 모놀리식 DB의 `master_db`를 같이 쓰고 있었다. 나뉜 것은 배포 단위뿐이어서,
스키마를 바꾸면 두 프로세스가 서로를 깨뜨릴 수 있었고 Flyway도 모놀리식이 돌렸다.

| | 전 | 후 |
|---|---|---|
| master-service의 DB | 모놀리식과 같은 DB | **`madp_master`** (`MADP_MASTER_DB_URL`) |
| master_db 마이그레이션 | 모놀리식 이력(`db/migration`)에 다른 스키마와 섞여 있다 | **`db/master`** 이력. 이력 테이블은 `master_db.flyway_schema_history` |
| remote 모드 모놀리식의 master 엔티티·저장소 | 스캔에 남아 같은 DB의 master_db로 검증했다 | **스캔에서 빠진다.** 이쪽 DB에 master_db가 없어도 뜬다 |

### 이력을 고치지 않고 나눈다

모놀리식 이력 V1은 네 스키마를 한 파일에 만든다. master 몫만 떼려고 이 파일을 고치면 이미
적용된 DB의 체크섬이 깨진다. 그래서 그대로 두고, 그 결과 중 master 몫(V1 테이블 · V3 인덱스 ·
V7 outbox)을 `db/master/V1__master_baseline.sql`로 모았다.

| 어디서 | `db/master`를 어떻게 돌리나 |
|---|---|
| master-service, 빈 `madp_master` | V1부터 모두 적용 |
| 모놀리식 (master가 같은 프로세스) | 모놀리식 이력 뒤에 이어서 돌린다. master_db가 이미 있으니 **V1은 baseline으로 건너뛰고** V2부터 적용 (`MasterSchemaMigrations`) |
| 모놀리식, `madp.master.remote=true` | 돌리지 않는다. master_db의 주인은 master-service다 |

두 경로는 같은 스키마에 도착해야 한다. 빈 DB 두 개에 각각 돌린 뒤 `master_db`의 컬럼·제약·인덱스
141줄이 같은지 확인했고, 그 비교를 `MasterSchemaMigrationTest`로 남겼다. 앞으로 master_db 변경을
모놀리식 이력에 넣으면 master-service DB에는 들어가지 않는다. 그래서 `MasterMigrationBoundaryTest`가
V12 뒤의 모놀리식 마이그레이션에서 `master_db`를 찾으면 실패시킨다.

### 옮기기 — `scripts/split-master-db.sh`

스키마는 Flyway가 만들고, 스크립트는 데이터만 옮긴다(`pg_dump --data-only`). 대상 테이블이 비어
있지 않으면 거부한다. 옮긴 뒤에는 테이블마다 행 수 · 행 전체 md5 · identity 시퀀스 값을 원본과 대조한다.

데모 DB로 해 본 결과:

| 단계 | 결과 |
|---|---|
| `madp_demo_master` 생성 → master-service 기동 | Flyway가 `db/master` V1 적용, 빈 테이블 |
| 스크립트 | 9개 테이블(outbox 239행 포함) 행 수·체크섬 모두 같음, identity 이어짐. 다시 돌리면 거부 |
| **모놀리식 DB의 `master_db` 이름을 바꿔 숨기고** remote 모드로 기동 | 정상 기동. 모놀리식은 master_db를 전혀 보지 않는다 |
| 대조 · 왕복 | 세 Read-Model 모두 `inSync`. master에서 품목을 고치면 세 Read-Model에 같은 버전으로 도착 |

### 남은 것

- **모놀리식 DB의 `master_db`는 빈 껍데기로 남는다.** 모놀리식 이력 V1이 만들기 때문에 없앨 수 없다.
  remote 모드는 읽지 않지만, 분리 뒤에 그 DB로 master를 같은 프로세스에 두고 띄우면 옮기기 전
  데이터를 본다. 되돌릴 때를 위해 스크립트는 지우지 않는다
- demand · production · scm은 여전히 한 DB · 한 이력이다. 같은 프로세스에 있는 동안은 나눌 이유가
  약하다. 떼어 낼 때 같은 방법(자기 이력 + baseline)을 쓴다

## 후속 5 — 릴레이 인스턴스가 둘일 때의 순서 (2026-09-22)

`OutboxRelay` 주석은 "인스턴스가 둘 이상이어도 같은 행을 동시에 집지 않는다"(`FOR UPDATE SKIP
LOCKED`)였다. 틀린 말은 아니지만 **순서는 지키지 못했다.** 뒤 릴레이가 앞 릴레이가 잡은 행을
건너뛰고 그 뒤를 먼저 보낸다.

지금까지 드러난 피해는 없었다. 스냅샷은 모두 버전(품목은 `version`, BOM·캘린더·라인은 스냅샷
시각)을 싣고, 소비자가 뒤집혀 온 것을 STALE로 버린다. 하지만 그것은 두 번째 방어선이다.
버전이 없는 사건형 이벤트(`master.bom.changed`, 앞으로 생길 것들)는 보낸 순서가 곧 일어난 순서여야
하고, "최소 한 번 · 순서대로"는 릴레이가 한 약속이다.

**재현 먼저.** 같은 품목 이벤트 60건을 두 릴레이(묶음 10건, 건당 5ms)로 동시에 비우는 통합
테스트(`OutboxRelayConcurrencyTest`)를 먼저 만들었고, 기존 코드에서 두 묶음이 겹쳐 실패했다.

**고친 것.**
- 묶음마다 트랜잭션 수준 advisory lock(`pg_try_advisory_xact_lock`, 스키마별 키)을 먼저 잡는다.
  못 잡으면 기다리지 않고 0을 돌려준다. 다른 릴레이가 보내는 중이고, 남은 것은 다음 회차가 잇는다
- 잠금은 커밋과 함께 풀리므로 다음 묶음은 앞 묶음이 발행 표시까지 끝난 뒤에야 시작된다
- 행 잠금은 `FOR UPDATE`로 바꿨다. 건너뛰지 않고 기다린다. 건너뛰는 순간 순서가 깨진다

결과: 같은 테스트가 3회 연속 통과(겹침 0, 60건이 outbox_id 순서 그대로). 다른 릴레이가 도는
중에 부른 회차는 기다리지 않고 0을 돌려준다.

리더 선출(인스턴스 하나만 릴레이)도 방법이지만, 그러면 리더가 죽었을 때 넘겨받는 것까지 만들어야
한다. 묶음 단위 잠금은 누가 돌든 한 번에 하나만 나가게 할 뿐이라 넘겨받을 것이 없다.

## 하지 않은 것

- **별도 Gradle 모듈** — 이 환경에 빌드 파일이 없다. 진입점만 나눴고, 모듈로 옮길 때 바뀌는
  것은 `masterservice` 패키지의 위치뿐이다.
- **compose · Dockerfile** — 같은 bootJar에서 진입점을 고르려면 `PropertiesLauncher`가 필요하다.
  빌드 파일과 함께 확인해야 해 손대지 않았다.
- **게이트웨이** — 클라이언트는 master API(:8081)와 나머지(:8080)를 따로 부른다.
