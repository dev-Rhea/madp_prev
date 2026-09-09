# 성능 측정 환경

8/27 개선 작업의 **Before/After를 비교할 수 있게 하려면 환경이 고정되어야 한다.**
JVM 힙이나 PostgreSQL 버퍼가 다른 상태로 잰 두 수치는 비교 대상이 아니다.

## 사용

```bash
# 3회 측정 → 중간값
./scripts/measure-batch.sh 1 2026-09-01 2026-09-30 3

# 개별 배치 완료 대기 (종료 코드로 성공/실패)
./scripts/wait-job.sh 901
```

`BASE_URL` 환경변수로 대상을 바꾼다 (기본 `http://localhost:8080/api/v1`).
결과는 `build/measurements/mrp-{타임스탬프}.tsv`에 TSV로 쌓인다.

## 고정할 것

측정할 때마다 **아래를 동일하게 맞춘다.** 하나라도 다르면 그 회차는 비교에서 뺀다.

| 항목 | 값 | 이유 |
| --- | --- | --- |
| JVM 힙 | `-Xms2g -Xmx2g` | 최소·최대를 같게 두면 측정 중 힙 확장이 일어나지 않는다 |
| GC | `-XX:+UseG1GC` | 기본값이지만 명시한다. 나중에 바뀌면 수치가 흔들린다 |
| GC 로그 | `-Xlog:gc*:file=build/gc.log` | 느려진 구간이 GC 때문인지 확인할 근거 |
| PG `shared_buffers` | 1GB | 데이터가 버퍼에 들어가느냐로 배가 갈린다 |
| PG `work_mem` | 16MB | 정렬·해시가 디스크로 흘러내리는 시점을 고정 |
| PG `max_connections` | 100 | 커넥션 풀 크기와 함께 고정 |
| 커넥션 풀 | HikariCP max 20 | 배치와 API가 같은 풀을 쓴다 |
| 더미 데이터 | 품목 10만 / BOM 33만 | `DummyDataSeeder` 기본값 |

```bash
java -Xms2g -Xmx2g -XX:+UseG1GC \
     -Xlog:gc*:file=build/gc.log \
     -jar app/build/libs/madp.jar
```

## 측정 절차

1. 앱과 PostgreSQL을 재시작한다 — 이전 측정의 캐시를 끌고 가지 않는다
2. 더미 데이터를 적재하고 `seed-verification.sql`로 건수를 확인한다
3. `measure-batch.sh`를 3회 실행한다
4. 중간값과 함께 **환경 표를 그대로 옮겨 적는다**

## 주의

**첫 회를 버리지 않는다.** JIT 워밍업과 콜드 버퍼가 섞인 값이지만, 그것도 운영에서
실제로 일어나는 상황이다. 개선 후 첫 회가 어떻게 변하는지가 오히려 정보다.
평균 대신 중간값을 쓰는 이유는 이상치 하나에 끌려가지 않기 위해서다.

**정직한 Before를 잰다.** 여기서 재는 것은 "상식적으로 작성한 첫 구현"이지 일부러
느리게 만든 코드가 아니다. 후자를 Before로 삼으면 개선 폭은 커 보이지만 아무것도
증명하지 못한다.

**벽시계를 쓰지 않는다.** 스크립트는 `durationMillis`(배치가 스스로 기록한 시간)를
읽는다. 접수 지연과 폴링 간격이 섞이면 무엇을 재는지가 흐려진다.

**측정 중에는 API를 두드리지 않는다.** 배치와 조회가 같은 커넥션 풀을 쓴다.

---

# 성능 개선 (8/27)

## 반드시 함께 켜야 하는 설정

`MrpBulkInsert`만 넣고 아래 옵션을 빠뜨리면 **개선 폭이 절반 이하로 줄어든다.**
`batchUpdate`는 같은 SQL을 N번 보내고, 그것을 다중 VALUES 한 문장으로 다시 쓰는 것은
드라이버의 일이다.

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/madp?reWriteBatchedInserts=true
```

```
INSERT INTO t VALUES (?)  × 1000    →    INSERT INTO t VALUES (?),(?),...,(?)
```

**두 가지를 따로 측정한다.** 한 번에 켜면 어느 쪽이 얼마나 기여했는지 알 수 없다.

| # | 상태 | 측정 |
| --- | --- | --- |
| 0 | JPA `saveAll` + IDENTITY | Before |
| 1 | `MrpBulkInsert` + 시퀀스 | `reWriteBatchedInserts` **없이** |
| 2 | 위 + `reWriteBatchedInserts=true` | After |

## chunkSize

```yaml
madp:
  scm:
    mrp:
      batch:
        result-chunk: 1000     # 기본값
```

한 번에 묶는 행 수다. **크다고 계속 빨라지지 않는다.**

| 값 | 결과 |
| --- | --- |
| 작다 (100) | 왕복이 늘어 느리다 |
| 적당 (500~2000) | 왕복과 메모리가 균형 |
| 크다 (10000+) | 드라이버가 배치 전체를 들고 있어 메모리가 튀고, 실패 시 어느 지점에서 깨졌는지 알기 어렵다 |

500 / 1000 / 2000 / 5000으로 각각 재서 꺾이는 지점을 기록한다.

## 커밋에 측정치를 남긴다

```
MRP batch (500k rows, 3 runs, median):
  before: XXm XXs (XXX rows/sec)
  after:  XXm XXs (XXX rows/sec)
```

---

# 소규모 측정 (품목 100건)

전체 데이터가 없을 때 쓴다. **구조는 그대로 두고 규모만 줄인다.**

```bash
./gradlew bootRun --args='--spring.profiles.active=local,seed --seed.scale=0.001'
```

| | 품목 | 레벨 |
| --- | --- | --- |
| `--seed.scale=0.001` | 100 (2/8/20/30/40) | 5단계 유지 |
| `--seed.scale=0.1` | 10,000 | 5단계 유지 |
| `--seed.scale=1.0` | 100,000 | 5단계 유지 |

레벨 구성이 유지되므로 **다단계 전개·LLC 순서·Pegging이 전부 동작한다.** 규모만 작다.

청크도 맞춰 줄인다 — 100행에 청크 1000은 아무 의미가 없다.

```yaml
madp:
  scm:
    mrp:
      batch:
        result-chunk: 100
```

## 이 규모에서 잴 수 있는 것과 없는 것

| 항목 | 100건에서 | 이유 |
| --- | --- | --- |
| **N+1 제거** | ✅ 그대로 드러난다 | **행 수가 아니라 쿼리 수**의 문제다. 조립 단계가 200쿼리 → 5쿼리 |
| 파이프라인 정합성 | ✅ | 전개·저장·Pegging·조회가 끝까지 도는지 |
| 멱등성·재시작 | ✅ | 행 수와 무관하다 |
| **JDBC 배치 insert** | ❌ | 100행 차이는 JVM 워밍업과 커넥션 셋업에 묻힌다 |
| **reWriteBatchedInserts** | ❌ | 위와 같음 |
| chunkSize 곡선 | ❌ | 꺾이는 지점이 나타날 만큼 행이 없다 |

## 그래서 지금 기록할 것

시간 대신 **쿼리 수**를 남긴다. 이건 100건에서도 정직한 수치다.

```yaml
logging:
  level:
    org.hibernate.SQL: DEBUG
```

```
MRP assembly (100 items):
  before: 205 queries   (5 + 품목 100 × 2)
  after:    5 queries
```

배치 insert의 Before/After는 **데이터가 갖춰진 뒤** 다시 잰다. 그전까지는
`JdbcBatchItemWriter` Todo를 완료로 표시하지 않는다 — 측정 없는 성능 개선은
개선이라고 말할 근거가 없다.

---

# 인덱스 · 캐시 측정 (8/28)

```bash
psql -h localhost -p 55432 -U madp -d madp -v plan=1 -v item=94248 \n     -f scripts/explain-queries.sql
./scripts/cache-hit-rate.sh
./scripts/cache-hit-rate.sh --reset-hint    # Cold/Warm 재측정 절차
```

## EXPLAIN — BUFFERS를 반드시 켠다

시간만 적으면 **"캐시 덕분 아니냐"는 반문에 답할 수 없다.** `shared read`가 줄어든
것은 캐시가 아니라 **실제로 읽을 블록이 줄었다**는 뜻이고, 인덱스가 일했다는 유일한
직접 증거다.

```
Before  Seq Scan on bom   (actual time=0.02..118.4 rows=330164)
          Buffers: shared read=2841
After   Index Scan using idx_bom_parent  (actual time=0.01..0.09 rows=6)
          Buffers: shared hit=4
```

순서: `ANALYZE` → 워밍업 1회 → 3회 측정 → 중간값. **워밍업을 건너뛰면 첫 실행의
디스크 읽기가 Before에 섞여 인덱스 효과가 부풀려진다.**

스크립트 끝에 `pg_stat_user_indexes`를 찍는다. **`idx_scan = 0`인 인덱스는 아무도
쓰지 않는다는 뜻**이고, 쓰지 않는 인덱스는 insert만 느리게 하므로 지워야 한다.

## 캐시 히트율 — Cold와 Warm을 둘 다

Warm만 보여주면 "두 번째부터 빠른 건 당연"이라는 반문에 답할 수 없다.

| | 절차 | 기대 |
| --- | --- | --- |
| Cold | 앱 재시작 → `redis-cli FLUSHDB` → API 1회 | 히트율 0% |
| Warm | 같은 API 20회 | 90% 이상 (운영 런북 목표) |

Cold에서 0%가 아니면 캐시가 비워지지 않은 것이다.

**카운터는 앱 메모리에 있어 재시작 외에는 리셋 방법이 없다.** `enableStatistics()`가
꺼져 있으면 전부 0으로 나오는데, 캐시가 안 도는 것이 아니라 세지 않는 것이다.
