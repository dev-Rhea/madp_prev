# MADP

**통합 공급망 Planning 플랫폼** — 수요계획에서 자재 발주까지, 계획이 왜 그렇게 나왔는지
끝까지 되짚을 수 있는 시스템.

도메인 흐름에 범용 APS의 MRP 깊이를 결합한다. 핵심은 **Low-Level Code 기반 다단계 MRP**와
**Pegging** — 자재 발주 한 건이 어느 생산계획에서 비롯됐는지 역추적한다.

```mermaid
flowchart LR
    subgraph MASTER["master · 기준정보"]
        ITEM[품목]
        BOM["BOM<br/>다단계 자기참조"]
        CAL[가동 캘린더]
    end

    subgraph DEMAND["demand"]
        DP["수요계획<br/>Forecast Consumption"]
    end

    subgraph PROD["production"]
        MPS["생산계획 MPS<br/>월→일 분배"]
        PO["생산순서<br/>EDD + 셋업 그룹핑"]
    end

    subgraph SCM["scm · 자재수급"]
        LLC["Low-Level Code"]
        MRP["MRP 엔진<br/>전개 · 순소요 · 리드타임 역산"]
        PEG["Pegging"]
        RISK["공급 위험도"]
    end

    DP --> MPS --> PO
    MPS --> MRP
    BOM --> LLC --> MRP
    CAL --> MRP
    ITEM --> MRP
    MRP --> PEG
    MRP --> RISK
    PEG -.역추적.-> MPS

    classDef core fill:#1f6feb,stroke:#1158c7,color:#fff
    class LLC,MRP,PEG core
```

**모든 도메인 간 참조는 `common-api`의 Port를 지난다.** 모듈끼리 직접 참조하지 않으며
ArchUnit이 기계적으로 강제한다 — 9월 MSA 분리 시 구현체만 갈아끼우기 위한 제약이다.

---

## 지금 상태

| | |
|---|---|
| **테스트** | 612개 통과 · 0 실패 (+ 통합 테스트 9클래스 70개, Docker 필요) |
| **소스** | main 274 파일 / 테스트 41 클래스 |
| **엔드포인트** | 14개 컨트롤러 (`/api/v1/**`) |
| **ADR** | 22건 |

> **소스 코드만 있는 저장소다.** Gradle 빌드 파일과 인프라 설정은 별도 환경에 있다.
> 검증은 Gradle 캐시의 jar로 `javac` + JUnit Platform을 직접 돌려서 했다 —
> **DB·Spring 컨테이너 없이 612개가 도는 것 자체가 설계 제약의 결과다.**

**실제로 실행해 본 것과 아직 못 해 본 것** — 정직하게 적는다.

| 항목 | 상태 |
|---|---|
| N+1 쿼리 수 | **측정됨** — `pg_stat_statements`로 셈. 1만 품목 조립 조회 19,988 → 2, MRP 154.6초 → 12.3초. 재면서 LLC 재계산 N+1(10만 품목 SELECT 99,888 → 5)을 찾아 수정 |
| 성능 수치 (Before/After) | **배치·인덱스 측정됨** — 품목 10만 MRP 111.7초, `reWriteBatchedInserts` 1.66배 ([perf-report](docs/perf-report.md)). 캐시 Warm 95.2% |
| Flyway V1~V12 + master 이력 | **실행됨** — 앱 기동 시 Flyway 자동 설정으로 검증·적용, `SchemaMigrationTest` 31/31 (Testcontainers). master_db 변경은 `db/master`로만 들어가고, 그 이력이 빈 DB에서 만든 스키마와 모놀리식 이력이 만든 master_db가 같은지 `MasterSchemaMigrationTest`가 본다 |
| 소비자 멱등성 (MSA ②) | **실행됨** — 중복·순서 역전·반영 실패 롤백·동시 전달을 실제 PostgreSQL에서 확인 (`EventConsumerGuardIntegrationTest` 4/4) |
| scm Read-Model (MSA ③) | **실행됨** — 품목·BOM·캘린더·확정 생산계획을 스냅샷 이벤트로만 채우고 `madp.scm.read-model.enabled`로 전환하면 MRP가 다른 모듈 테이블을 읽지 않는다. 품목 1만·10만 DB에서 원천으로 돌린 MRP와 결과 행·Pegging·예외가 전부 일치(160,037 / 1,564,835행, 차이 0). `/reconcile`이 체크섬으로 drift를 잡는다 |
| master 서비스 분리 (MSA ④) | **실행됨** — master를 별도 프로세스·별도 DB(`madp_master`, 자기 Flyway 이력)로 띄우고 Kafka(아웃박스 릴레이)·HTTP로 연결. 데모 전 구간이 분리 전과 같은 숫자. master가 꺼져도 MRP·계획 등록·생산순서·수요계획 등록이 모두 정상 — scm·production·demand가 각자 Read-Model을 읽는다. 반영에 실패한 이벤트는 소비자 그룹별 DLT에 남고 master 없이 다시 반영한다. 비용·효과는 [msa-master-split](docs/msa-master-split.md) |
| 위험도 SQL ↔ Java 대조 | **실행됨** — 처음 돌린 날 8/8 실패(Querydsl `CASE` 파라미터)를 잡았고 수정 후 8/8 |
| 시퀀스 할당 규칙 | **실행됨** — `SequenceAllocationTest` 11/11 |
| Spring Batch Job 실행 | **실행됨** — 품목 10만 MRP Job 완료, 메타 테이블 기록·실패 회차 종료 처리 확인 |
| ArchUnit 규칙 | **실행됨** — 6개 전부 통과. 심어 넣은 위반 1건이 규칙 3에서 잡히는 것까지 확인 |
| Querydsl 런타임 (Hibernate 7) | **실행됨** — MRP·위험도·생산순서 조회가 실제 DB에서 동작. 위험도 쿼리는 결함 수정 후 |

---

## 이 프로젝트가 실제로 푸는 문제

### 1. Low-Level Code — MRP 정확도의 뿌리

같은 자재가 BOM 여러 레벨에 동시에 등장한다.

```
FG-A
 ├─ SA-ENGINE ×1        (레벨 1)
 │   ├─ RM-BLOCK ×1
 │   └─ BOLT-M8 ×12     (레벨 2)
 └─ BOLT-M8 ×4          (레벨 1)   ← 같은 볼트가 두 레벨에
```

레벨 1에서 볼트 소요를 확정해버리면 레벨 2에서 올라올 1,200개를 놓친다. **예외도 에러도
없이 조용히 틀린다** — 계획자는 결품이 나기 전까지 모른다.

LLC(그래프에서 등장하는 가장 깊은 레벨)를 미리 계산해 **레벨 오름차순으로 전개**한다.
→ [ADR-0015](docs/adr/)

### 2. Pegging — 계획이 스스로를 증명한다

"볼트 12,000개를 9/10에 발주"라는 숫자만으로는 조치할 수 없다. 계획자가 알아야 하는 건
**"그중 8,000개는 A차종 9월 계획에서, 4,000개는 B차종에서"** 다.

상위로 올라갈 때 **기여 비율로 배분**한다. 볼트 100개가 반제품 B에서 왔고 B의 소요 50개가
P1(30)·P2(20)에서 왔다면, P1 몫은 30이 아니라 `100 × 30/50 = 60`이다.
→ [ADR-0009](docs/adr/)

### 3. 생산순서 — 충돌하는 두 목표

EDD(납기 우선)와 셋업 그룹핑(색 교체 최소화)은 서로 반대로 당긴다. 순수 EDD면 전환이
최대가 되고, 순수 그룹핑이면 전환은 0이지만 납기를 놓친다.

**제한된 앞보기**로 절충한다 — EDD 순서를 기본으로 두고 앞 N개 이내에서만 같은 그룹을
당겨온다. 그 창이 곧 납기 양보의 상한이다. 결과에 **그룹핑 없이 EDD만 했을 때의 전환
횟수**를 함께 담아, "줄였다"가 주장이 아니라 수치가 되게 한다.
→ [ADR-0018](docs/adr/)

### 4. 위험도 — 비율이 아니라 날짜로

기존 설계는 `(재고 + 발주잔량) / 소요량`이었다. 이 식에는 **시점 개념이 없어서** 계획자가
실제로 묻는 질문에 답하지 못한다 — *"지금 발주해도 늦는가?"*

리드타임을 역산한 발주 착수일과 오늘을 비교한다. 저장된 판정(감사용)과 조회 시점 재판정
(운영용)을 **둘 다** 내려보내 "계획 이후 상황이 나빠진 건"을 짚는다.
→ [ADR-0016](docs/adr/)

---

## 구현하며 실제로 잡은 결함

전부 **조용히 틀리는** 종류다. 예외가 나지 않아 테스트를 쓰지 않았으면 못 찾았다.

| 결함 | 결과 |
|---|---|
| BOM 전개 깊이 가드가 죽은 코드 | 요청값을 상한으로 깎아 검사에 도달 못 함. 잘린 트리가 정상 응답으로 나감 |
| Pegging이 상위 수량을 그대로 물려줌 | 근거가 틀린 채로 기록됨 |
| 캘린더가 "비가동일"과 "미등록일"을 구분 못 함 | 미등록 구간을 휴일로 오해해 발주일이 한없이 앞당겨짐 |
| 월→일 분배가 소수 잔여를 흘림 | 총합이 목표보다 작아짐 |
| ArchUnit 패턴이 0건을 검사하고 통과 | 전부 초록인데 아무것도 안 지켜지는 상태 |
| 조립 단계 N+1 | 품목마다 재고·입고예정 조회. 10만 품목이면 쿼리 20만 번 |
| LLC 재계산 N+1 | 직접 ID를 정하는 엔티티를 `saveAll` → 행마다 SELECT. BOM 변경 뒤 첫 MRP에 1분 |
| `item`·`bom`에 인덱스 0개 | ERD가 명시한 4개가 누락. MRP가 매 회차 BOM 풀스캔 |
| Redis 통계가 꺼져 있었음 | 히트율이 전부 0으로 나와 "캐시가 안 돈다"는 틀린 결론을 낼 뻔함 |

---

## 성능 작업

수치는 [`docs/perf-report.md`](docs/perf-report.md)에 정리했다. 전부 실측이다 —
측정 없는 성능 개선은 개선이라고 말할 근거가 없다.

무엇을 왜 고쳤는지는 확정되어 있다.

- **N+1 제거** — 조립 단계의 재고·입고예정 조회를 품목 수와 무관한 2쿼리로.
  재면서 찾은 LLC 재계산의 행별 SELECT도 제거
- **IDENTITY → 시퀀스 + JDBC 배치 insert** — IDENTITY는 생성 키를 받으려고 매 행마다 즉시
  insert를 날려 **배치를 원천 봉쇄한다**. 겸해서 Pegging이 결과 행 ID를 저장 전에 알게 되어
  되읽기가 사라졌다
- **누락 인덱스 7개** — ERD 명시분 4개 + 최근 변경으로 생긴 경로 3개
- **커서 페이징** — MRP 결과·생산순서. offset은 뒤로 갈수록 앞 행을 읽고 버린다

측정 도구는 [`scripts/`](scripts/README.md)에 있다. **`BUFFERS`를 켜고 `shared read` 감소를
남기도록** 되어 있는데, 시간만 적으면 "캐시 덕 아니냐"는 반문에 답할 수 없기 때문이다.

---

## 문서

| | |
|---|---|
| [ADR 22건](docs/adr/) | 왜 그렇게 정했는가. **연기한 결정도 남긴다** |
| [데모 시나리오](docs/demo-scenario.md) | 3분. 수요계획 → MRP → Pegging → 위험도 |
| [성능 리포트](docs/perf-report.md) | 측정 절차와 결과 |
| [측정 스크립트](scripts/README.md) | 환경 고정, EXPLAIN, 캐시 히트율 |

설계 문서(ERD·API 명세·에러 코드·「날짜·수량 계산 규칙」)는 Notion에서 관리한다.

---

## 모듈 구성

| 모듈 | 핵심 |
|---|---|
| `common/common-api` | 가동일 계산 커널, 도메인 간 조회 Port. **Spring·JPA 의존 0** |
| `common/common-web` | `ApiResponse` 봉투, `ErrorCode` 100종, 전역 예외 변환, TraceId |
| `common/common-jpa` | 감사 컬럼, Querydsl · Redis 캐시(TTL 표 포함) |
| `common/common-event` | 도메인 이벤트 payload. **의존 0** |
| `domain/master` | 품목 · BOM(순환참조 검증, 정/역전개) · 공장 · 라인 · 캘린더 |
| `domain/demand` | 수요계획, Forecast Consumption |
| `domain/production` | 생산계획(MPS), 월→일 분배, **생산순서(EDD + 셋업 그룹핑)** |
| `domain/scm` | **LLC · MRP 엔진 · Pegging · Lot Sizing · 위험도**, 배치 |
| `app` | 부트스트랩, 더미 데이터 시더, 배치 상태 API, ArchUnit |

## 설계 제약

**순수 도메인 서비스에는 Spring 애노테이션이 없다.** `domain/service` 아래 계산기들은
프레임워크를 모르고, 빈 등록은 `config`가 맡는다.
→ [ADR-0002](docs/adr/)

**계산 규칙은 문서의 기대값 표가 그대로 테스트다.** 「날짜·수량 계산 규칙」의 Lot Sizing
7행, 순소요량 4행, Lead Time Offsetting 6행이 테스트로 고정되어 있다.

**BigDecimal만 쓴다.** 수량에 `double`을 쓰면 다단계 전개에서 오차가 누적된다.
계산 정밀도 6, 저장 정밀도 3, 올림 방향은 CEILING — 자재는 남는 쪽보다 모자라는 쪽이
항상 더 나쁘다. → [ADR-0008](docs/adr/)

## 기술 스택

Java 21 · Spring Boot 4.1 · Spring 7 · Hibernate 7.4 · Spring Batch 6 · Jackson 3 ·
Querydsl(OpenFeign 포크) · PostgreSQL 16 · Redis

Boot 4 전환에서 실측한 것들 — Jackson 3 단독 오토컨피그, `HttpStatus.UNPROCESSABLE_ENTITY`
deprecation, Batch 6의 패키지 이동과 `JobParameters.equals`가 **이름만 비교**하는 동작.
→ [ADR-0005 · 0006 · 0007 · 0017](docs/adr/)
