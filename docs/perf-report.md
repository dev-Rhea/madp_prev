# 성능 리포트

> **상태: 미측정.** 아래 표의 수치 칸은 비어 있다. 앱과 PostgreSQL이 뜬 환경에서
> [`scripts/`](../scripts/README.md)의 절차대로 채운다.
>
> 빈칸을 그럴듯한 숫자로 메우지 않는 이유는 하나다 — **나중에 실제로 측정할 때
> 그 수치를 믿게 만드는 유일한 방법이기 때문이다.** ([ADR-0022](adr/))

---

## 무엇을 고쳤나

측정 전이지만 **무엇이 왜 느렸는지는 확정되어 있다.** 넷 다 코드를 읽어서 알 수 있는
종류이며, 추측으로 넣은 최적화는 없다.

| # | 문제 | 조치 |
|---|---|---|
| 1 | 조립 단계 **N+1** — 품목마다 재고·입고예정 조회 | 집계 쿼리 2개로 대체. 품목 수와 무관한 5쿼리 고정 |
| 2 | **IDENTITY가 JDBC 배치를 원천 봉쇄** | 시퀀스 + `JdbcTemplate.batchUpdate` |
| 3 | `item`·`bom`에 **인덱스 0개** | ERD 명시 4개 + 신규 경로 3개 |
| 4 | offset 페이징 | 커서 페이징 (MRP 결과 · 생산순서) |

---

## 1. N+1 제거 — 쿼리 수

**이건 소규모 데이터에서도 측정된다.** 행 수가 아니라 쿼리 수의 문제이기 때문이다.

```java
// before — 품목 수 × 2
for (ItemInfo item : items) {
    inventoryRepository.findByItemId(item.itemId());
    scheduledReceiptRepository.search(item.itemId(), null, null);
}

// after — 2
inventoryRepository.sumAvailableByItem();
scheduledReceiptRepository.findAllArrivingBefore(lastRequireDate);
```

| 품목 수 | before | after |
|---|---|---|
| 100 | 205 | 5 |
| 10,000 | 20,005 | 5 |
| 100,000 | 200,005 | 5 |

*(예상치. `logging.level.org.hibernate.SQL=DEBUG`로 세어 채울 것)*

**품목 ID로 거르지 않았다.** `IN (… 10만 개 …)`은 대안이 아니다 — 파싱과 플랜 수립이
스캔보다 오래 걸린다. 통째로 읽어 메모리에서 나눈다. 입고예정만 날짜로 자르는데,
소요 구간 밖의 도착분은 어차피 차감 대상이 아니기 때문이다.

---

## 2. JDBC 배치 insert

### 왜 IDENTITY가 문제인가

Hibernate는 생성 키를 받아야 하므로 **매 행마다 insert를 즉시 날린다.** 묶을 수가 없다.
50만 행이면 왕복 50만 번이고, 이건 튜닝으로 줄일 수 있는 종류가 아니라 구조적 봉쇄다.

시퀀스로 바꾸면 두 가지가 동시에 풀린다.

1. 배치가 가능해진다
2. **Pegging이 결과 행 ID를 저장 전에 알게 된다** — 이쪽이 더 결정적이다. 이전에는
   결과를 저장하고 되읽어야 근거를 붙일 수 있었다

```sql
SELECT nextval('scm_db.mrp_result_seq') FROM generate_series(1, ?)
```

### 두 가지를 따로 잰다

한 번에 켜면 어느 쪽이 얼마나 기여했는지 알 수 없다.

| # | 상태 | 소요 시간 (3회 중간값) | rows/sec |
|---|---|---|---|
| 0 | JPA `saveAll` + IDENTITY | | |
| 1 | `MrpBulkInsert` + 시퀀스 | | |
| 2 | 위 + `reWriteBatchedInserts=true` | | |

`reWriteBatchedInserts`는 **애플리케이션 코드가 아니라 데이터소스 URL 설정**이다.
`batchUpdate`는 같은 SQL을 N번 보내고, 그것을 다중 VALUES 한 문장으로 다시 쓰는 것은
드라이버의 일이다.

```
INSERT INTO t VALUES (?) × 1000   →   INSERT INTO t VALUES (?),(?),…,(?)
```

### chunkSize

| result-chunk | 소요 시간 | 메모리 |
|---|---|---|
| 500 | | |
| 1,000 (기본) | | |
| 2,000 | | |
| 5,000 | | |

**크다고 계속 빨라지지 않는다.** 드라이버가 배치 전체를 들고 있어 메모리가 튀고,
실패했을 때 어느 지점에서 깨졌는지 알기 어려워진다. 꺾이는 지점을 찾아 기록한다.

---

## 3. 인덱스

### ERD에 있었는데 엔티티에 없던 것

`item`과 `bom`에 **인덱스가 하나도 없었다.**

| 인덱스 | 용도 | 없을 때 |
|---|---|---|
| `idx_bom_parent` | 정전개 | **MRP가 매 회차 BOM 풀스캔** |
| `idx_bom_child` | 역전개(Where-used) | 단종 영향도 조회 풀스캔 |
| `idx_item_type_plant` | 품목 목록 | 매 조회마다 10만 행 스캔 |
| `idx_item_name` | 키워드 검색 | 위와 같음 |

### 최근 변경으로 생긴 경로

셋 다 **기존 인덱스의 선두 컬럼이 맞지 않아** 못 타는 경우다.

| 인덱스 | 왜 기존 것으로 안 되는가 |
|---|---|
| `idx_sr_date` | `idx_sr_item_date`는 선두가 `item_id`. 날짜만으로 훑는 스캔에 안 쓰인다 |
| `idx_mrp_plan_started` | `findLatestFinished()`가 status를 **부등호**로 거른다. status 선두로는 탐색 불가 |
| `idx_mrp_result_release_date` | `idx_mrp_result_release`는 선두가 `order_type`. **PostgreSQL은 skip scan을 하지 않는다** |

### 측정 결과

```bash
psql -d madp -v plan=1 -v item=1001 -f scripts/explain-queries.sql
```

| 쿼리 | before (time / shared read) | after (time / shared read) |
|---|---|---|
| BOM 정전개 | | |
| BOM 역전개 | | |
| 품목 목록 | | |
| MRP 결과 커서 | | |
| 위험도 | | |
| 입고예정 일괄 | | |
| 최근 완료 회차 | | |

**`shared read` 감소를 반드시 함께 적는다.** 시간만 쓰면 *"캐시 덕분 아니냐"* 는 반문에
답할 수 없다. shared read가 줄었다는 것은 캐시가 아니라 **실제로 읽을 블록이 줄었다**는
뜻이고, 인덱스가 일했다는 유일한 직접 증거다.

```
Before  Seq Scan on bom                      Buffers: shared read=2841
After   Index Scan using idx_bom_parent      Buffers: shared hit=4
```

### 쓰이지 않는 인덱스

스크립트 끝에서 `pg_stat_user_indexes`를 찍는다. **`idx_scan = 0`인 인덱스는 아무도
쓰지 않는다는 뜻**이고, 쓰지 않는 인덱스는 insert만 느리게 하므로 지워야 한다.

| 인덱스 | idx_scan | 조치 |
|---|---|---|
| | | |

---

## 4. 캐시 히트율

```bash
./scripts/cache-hit-rate.sh
```

| 캐시 | Cold | Warm | TTL |
|---|---|---|---|
| `master:calendar` | | | 24h |
| `master:item` | | | 1h |
| `production:orders` | | | 30m |
| `scm:risk` | | | 10m |

**Cold와 Warm을 둘 다 잰다.** Warm만 보여주면 *"두 번째부터 빠른 건 당연"* 이라는 반문에
답할 수 없다. Cold에서 0%가 아니면 캐시가 비워지지 않은 것이다.

> 측정에 앞서 `enableStatistics()`를 켜야 했다. 꺼져 있으면 `cache.gets`가 전부 0으로
> 나오는데, **캐시가 안 도는 것이 아니라 세지 않는 것**이라 "히트율 0%"라는 틀린 결론을
> 낼 뻔했다.

---

## 측정 환경

**고정하지 않으면 두 수치는 비교 대상이 아니다.** 전체 표는
[`scripts/README.md`](../scripts/README.md)에 있다.

| | |
|---|---|
| JVM | `-Xms2g -Xmx2g -XX:+UseG1GC` |
| PostgreSQL | `shared_buffers=1GB`, `work_mem=16MB` |
| 커넥션 풀 | HikariCP max 20 |
| 데이터 | 품목 10만 / BOM 33만 (`--seed.scale=1.0`) |
| 측정 | 3회 → **중간값** (평균 아님) |

**첫 회를 버리지 않는다.** JIT 워밍업과 콜드 버퍼가 섞인 값이지만 운영에서 실제로
일어나는 상황이고, 개선 후 그 값이 어떻게 변하는지가 오히려 정보다.

**벽시계를 쓰지 않는다.** 배치가 스스로 기록한 `durationMillis`를 읽는다. 접수 지연과
폴링 간격이 섞이면 무엇을 재는지 흐려진다.

---

## 측정하지 않은 것

| 항목 | 왜 |
|---|---|
| 파티셔닝 | 넣지 않았다. 단일 Plant 회차에는 나눌 대상이 없고, 품목 범위로 나누면 소요 합산이 깨진다 ([ADR-0021](adr/)) |
| 동시 사용자 부하 | 8월 범위 밖. 배치와 조회가 같은 풀을 쓰므로 함께 재야 의미가 있다 |
| Redis 지연 | 로컬 단일 인스턴스라 네트워크 왕복이 실제 환경과 다르다 |
