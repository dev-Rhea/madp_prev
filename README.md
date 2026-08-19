# MADP

통합 공급망 Planning 플랫폼. 도메인 흐름에 범용 APS의 MRP 깊이를 결합한다.

> **현재 상태 — 소스 코드만 있는 저장소다.** Gradle 빌드 파일과 인프라 설정은 아직 없다.
> 이 저장소는 순수 도메인 로직과 API 계층을 먼저 쌓아 올린 결과물이다.
> 빌드 구성은 별도 환경에서 진행 중이다.

## 무엇이 들어 있나

334개의 단위 테스트가 통과하는 상태이며, **MRP 정확도의 뿌리가 되는 계산 로직이
DB·Spring 없이 검증된다.**

| 모듈 | 핵심 |
|---|---|
| `common/common-api` | 가동일 계산 커널 (`WorkingDayCalculator`), 도메인 간 조회 Port |
| `common/common-web` | `ApiResponse` 봉투, `ErrorCode` 94종, 전역 예외 변환, TraceId 필터 |
| `common/common-jpa` | 감사 컬럼, Querydsl · Redis 캐시 설정 |
| `common/common-event` | 도메인 이벤트 payload (의존 0) |
| `domain/master` | 품목 · BOM(순환참조 검증, 정/역전개) · 공장 · 라인 · 캘린더 |
| `domain/demand` | 수요계획, Forecast Consumption |
| `domain/production` | 생산계획(MPS), 월→일 분배 |
| `domain/scm` | **Low-Level Code, 순소요량, Lead Time Offsetting, Lot Sizing, Pegging** |

## 설계에서 붙들고 있는 것

**도메인 모듈은 서로를 참조하지 않는다.** 타 도메인 조회는 전부 `common-api`의 Port를
경유한다. 모놀리식이라 컴파일은 통과하므로 ArchUnit이 기계적으로 강제한다.
9월 서비스 분리 시 구현체만 갈아끼우면 되도록 하기 위한 제약이다.

**순수 도메인 서비스에는 Spring 애노테이션이 없다.** `domain/service` 아래 계산기들은
프레임워크를 모르고, 빈 등록은 `config` 패키지가 맡는다. 덕분에 인프라 없이
밀리초 단위로 테스트가 돈다.

**계산 규칙은 테스트로 고정되어 있다.** 「날짜·수량 계산 규칙」 문서의 기대값 표
(Lot Sizing 7행, 순소요량 4행, Lead Time Offsetting 6행)가 그대로 테스트다.

## 이 코드가 막아내는 것들

구현하면서 실제로 잡은 문제들이다. 전부 **조용히 틀리는** 종류다.

- **BOM 전개 깊이 가드가 죽은 코드였다** — 요청값을 상한으로 깎아버려 검사에 도달하지
  못했다. 20레벨 넘는 BOM이 잘린 트리를 정상 응답으로 나갔을 것이다
- **Pegging이 상위 수량을 그대로 물려줬다** — 기여 비율로 배분해야 근거가 맞는다
- **캘린더가 "비가동일"과 "미등록일"을 구분하지 못했다** — 미등록 구간을 휴일로 오해해
  발주일이 한없이 앞당겨진다
- **월→일 분배가 소수 잔여를 흘렸다** — 총합이 목표보다 작아진다
- **ArchUnit 패턴이 0건을 검사하고 통과했다** — 전부 초록인데 아무것도 안 지켜지는 상태

## 문서

설계 문서·ADR은 Notion에서 관리한다. 주요 결정은 ADR 12건으로 남아 있다.
