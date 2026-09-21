# JPA 배치 insert가 안 먹힐 때 — IDENTITY는 튜닝 대상이 아니라 구조적 봉쇄다

> MRP 한 회차가 결과 156만 행을 쓴다. `hibernate.jdbc.batch_size`를 아무리 만져도 빨라지지
> 않았다. 값을 잘못 잡은 것이 아니라, **그 설정이 적용될 수 없는 상태**였다.

## 1. 증상 — batch_size를 바꿔도 아무 일도 없다

```yaml
spring:
  jpa:
    properties:
      hibernate:
        jdbc:
          batch_size: 500     # 100으로 줄여도, 1000으로 늘려도 같다
        order_inserts: true
```

로그를 켜면 이유가 보인다. insert가 **한 행씩** 나간다. 묶이지 않는다.

## 2. 원인 — 생성 키는 insert 후에만 알 수 있다

엔티티가 IDENTITY 전략이면 PK를 DB가 정한다.

```java
@Id
@GeneratedValue(strategy = GenerationType.IDENTITY)
private Long id;
```

Hibernate는 `persist()` 시점에 그 엔티티를 영속성 컨텍스트에 넣어야 하고, 그러려면 **식별자가
있어야 한다.** IDENTITY에서 식별자를 얻는 방법은 하나뿐이다 — insert를 지금 보내고 생성된 키를
받아오는 것. 그래서 쓰기 지연 큐에 쌓을 수가 없다. 쌓을 수 없으면 묶을 수도 없다.

이건 설정으로 줄일 수 있는 비용이 아니다. **IDENTITY와 배치 insert는 함께 쓸 수 없다.**
50만 행이면 왕복 50만 번이고, 그 구조를 놔둔 채 할 수 있는 튜닝은 없다.

## 3. 시퀀스로 바꾸면 — 그리고 더 결정적인 것 하나

```sql
SELECT nextval('scm_db.mrp_result_seq') FROM generate_series(1, ?)
```

한 번의 왕복으로 필요한 만큼 ID를 미리 받는다. 이제 행들을 모아 `JdbcTemplate.batchUpdate`로
한꺼번에 보낼 수 있다. 여기까지는 예상했던 이득이다.

**예상하지 못했던 쪽이 더 컸다.** MRP 결과에는 Pegging(역추적) 행이 딸린다. "이 볼트 발주는
어느 생산계획 때문인가"를 기록하는 테이블인데, 이 행은 `mrp_result_id`를 가리킨다.

IDENTITY였을 때의 순서는 이랬다.

```
결과 행 저장 → DB가 정한 ID를 되읽기 → 그 ID로 Pegging 행 만들기 → 저장
```

계산 중의 Pegging 노드는 `(품목, 소요일)`로만 식별된다. 결과를 저장하고 **되읽어야** 근거를
붙일 수 있었다. 시퀀스로 바꾸니 ID가 저장 전에 손에 들어온다. 되읽기가 통째로 사라졌고,
Pegging은 `nextval`을 insert 안에서 호출하므로 왕복이 아예 없다.

```java
List<Long> ids = allocateIds(ALLOCATE_RESULT_BLOCKS, results.size());
for (int i = 0; i < results.size(); i++) {
    results.get(i).assignId(ids.get(i));   // 저장 전에 ID가 정해진다
}
```

`assignId`는 이미 ID가 붙어 있으면 예외를 던진다. 조용히 덮어쓰면 Pegging이 엉뚱한 행을
가리키게 되고, 그건 근거가 틀렸다는 뜻이다.

성능 때문에 시작한 변경이 **저장 순서 제약을 없앴다.** "IDENTITY 쓰지 마세요"라는 조언이 흔한
것에 비해, 이쪽 이득은 직접 겪기 전에는 잘 보이지 않는다.

## 4. reWriteBatchedInserts — 코드가 아니라 드라이버 설정

`batchUpdate`는 같은 SQL을 N번 보낸다. 그것을 다중 VALUES 한 문장으로 다시 쓰는 것은
**PostgreSQL JDBC 드라이버의 일이고, URL 옵션으로 켠다.**

```
jdbc:postgresql://host:5432/madp?reWriteBatchedInserts=true
```

```
INSERT INTO t VALUES (?) × 1000   →   INSERT INTO t VALUES (?),(?),…,(?)
```

애플리케이션 코드는 한 줄도 다르지 않다. **그래서 둘을 따로 재야 한다.** 한꺼번에 켜면 어느
쪽이 얼마나 기여했는지 영원히 모른다.

## 5. 수치

확정 생산계획 44,000건(완제품 2,000 × 9월 22가동일)으로 MRP 한 회차. 결과 156만 행 ·
Pegging 193만 행 · 예외 172만 행을 쓴다. 회차마다 앱과 PostgreSQL을 재시작하고 결과 테이블을
비운 뒤 1회씩, 3번 재서 중간값을 쓴다.

| # | 상태 | 3회 (초) | 중간값 | rows/sec |
|---|---|---|---|---|
| 0 | JPA `saveAll` + IDENTITY | — | **측정 못 함** | — |
| 1 | JDBC 배치 + 시퀀스 | 188.1 · 168.4 · 185.0 | **185.0초** | 8,459 |
| 2 | 위 + `reWriteBatchedInserts=true` | 111.7 · 120.3 · 107.5 | **111.7초** | 14,010 |

**URL 옵션 하나가 1.66배다.**

**0번을 재지 못한 이유를 적어 둔다.** IDENTITY 버전은 이미 코드가 바뀐 뒤였고, 그 시점의
애플리케이션은 부팅을 막는 다른 결함들 때문에 뜨지 않는다. 되살리려면 옛 코드에 그 결함들만
골라 고쳐 넣어야 하는데, 그렇게 만든 것은 "상식적으로 작성한 첫 구현"이 아니라 **비교를 위해
조립한 물건**이다. 빈칸으로 두는 편이 낫다고 판단했다.

그 대신 3장의 논증은 남는다 — IDENTITY에서 배치가 불가능한 것은 측정이 아니라 계약의 문제다.

### chunkSize는 바꿀 근거가 없었다

| result-chunk | 중간값 | rows/sec |
|---|---|---|
| 500 | 124.7초 | 12,544 |
| 1,000 (기본) | 111.7초 | 14,010 |
| 2,000 | 113.1초 | 13,832 |
| 5,000 | 104.0초 | 15,041 |

**꺾이는 지점이 이 측정으로는 안 보인다.** 한 설정 안에서 회차 간 차이(102~120초)가 설정
사이의 차이보다 크다. 말할 수 있는 것은 "500은 느리고 그 위로는 잡음 안"이다. 기본값을 바꿀
근거가 없으므로 바꾸지 않았다.

## 6. 규모에서 먼저 부딪힌 것은 시간이 아니라 메모리였다

힙 2GB에서 3회 중 1회가 `OutOfMemoryError`로 죽었다. 앱을 재시작하지 않고 연달아 돌렸을
때다. 결과·Pegging·예외 약 520만 행을 계산 결과로 전부 메모리에 올린 채 쓴다.

**이 규모에서 한계는 쓰기 속도가 아니라 메모리다.** 다음에 손댈 곳은 chunkSize가 아니라
결과를 스트리밍으로 쓰는 쪽이다.

## 측정을 믿게 만드는 조건

수치를 적을 때 같이 적어야 하는 것들이다.

- **환경 고정** — JVM `-Xms2g -Xmx2g -XX:+UseG1GC`, PostgreSQL `shared_buffers=1GB`,
  HikariCP max 20. 여기가 다르면 위 표와 비교할 수 없다
- **회차 간 격리** — 회차마다 앱·DB 재시작, 결과 테이블 비움. 안 그러면 버퍼 캐시가 뒤 회차를
  도와준다
- **중간값, 첫 회 포함** — 평균은 이상치 하나에 끌려간다. 첫 회는 콜드 스타트이고, 그것도
  운영에서 실제로 일어나는 상황이라 버리지 않는다
- **벽시계가 아니라 배치가 기록한 시간** — 접수 지연과 폴링 간격이 섞이면 무엇을 재는지
  흐려진다
- **쿼리는 `EXPLAIN (ANALYZE, BUFFERS)`** — 시간만 적으면 "캐시 덕 아니냐"에 답할 수 없다

---

## 정리

- IDENTITY는 배치 insert를 **불가능하게** 한다. batch_size를 만지는 것은 의미가 없다
- 시퀀스로 바꾸면 배치가 열리고, 연관 행이 부모 ID를 필요로 하는 저장 순서 문제까지 풀린다
- `reWriteBatchedInserts`는 드라이버 설정이다. 코드 변경과 **따로 재야** 기여도를 안다
- 못 잰 것은 못 잰 대로 적는다. 조립한 Before는 수치가 아니라 연출이다

구현과 측정 스크립트는 [MADP](https://github.com/dev-Rhea/madp_prev)의 `MrpBulkInsert`와
`scripts/`에 있다. 전체 리포트는 `docs/perf-report.md`.
