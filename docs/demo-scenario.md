# 데모 시나리오 — 3분

수요계획 → 생산계획 → 생산순서 → MRP → Pegging → 위험도.

**이 데모의 목적은 "동작한다"를 보여주는 게 아니다.** CRUD가 도는 것은 아무도 궁금해하지
않는다. 보여줄 것은 하나다 — **BOLT-M8이 BOM 두 레벨에 동시에 등장하고, 그 소요가 제대로
합산되며, 왜 그 수량인지 역추적된다.**

## 준비

```bash
./scripts/demo-seed.sh                              # 시연용 데이터
./gradlew bootRun --args='--spring.profiles.active=local'

API=http://localhost:8080/api/v1
JSON='Content-Type: application/json'   # 없으면 POST가 415로 거부된다
```

**시드는 빈 DB에 넣는다.** 10만 품목 시드와 품목 ID는 겹치지 않지만, 그 DB의 확정 계획이
생산순서와 MRP에 섞인다. ID는 응답에서 받아 변수로 쓴다 — 재실행하면 값이 바뀐다.

시드가 만드는 BOM은 이렇게 생겼다.

```
FG-A  (완제품, 리드타임 3가동일)
 ├─ SA-ENGINE ×1        (반제품, 리드타임 2가동일)
 │   ├─ RM-BLOCK ×1     (원자재, 리드타임 5달력일)
 │   └─ BOLT-M8  ×12    ← 레벨 2
 └─ BOLT-M8  ×4         ← 레벨 1, 같은 볼트
```

**BOLT-M8이 두 레벨에 걸쳐 있는 것이 이 데모의 전부다.**

---

## 0:00 — 문제 제기 (20초)

> "자재 하나가 BOM 여러 레벨에 동시에 들어가는 건 흔합니다. 볼트, 나사, 와셔 같은
> 공용 부품이 그렇죠. 이때 얕은 레벨에서 소요량을 확정해버리면 깊은 레벨에서 올라올
> 소요를 놓칩니다. **예외도, 에러도 나지 않습니다.** 결품이 날 때까지 아무도 모릅니다."

화면에 위 BOM 트리를 띄운 채로 말한다.

```bash
curl "$API/boms/1001/explode" | jq
```

응답에서 `BOLT-M8`이 레벨 1과 2에 각각 나오는 것을 짚는다.

---

## 0:20 — 수요 → 생산계획 (30초)

```bash
# 10월 FG-A 3,000대 — 분배만 보여 주고 확정하지 않는다
DEMAND=$(curl -s -X POST "$API/demand-plans" -H "$JSON" \
  -d '{"salesChannelId":1,"itemId":1001,"yearMonth":"2026-10","targetQty":3000}' | jq .data.demandPlanId)
curl -s -X POST "$API/demand-plans/$DEMAND/confirm" > /dev/null

# 월 → 일 분배 (가동일 기준)
curl -s -X POST "$API/production-plans/explode" -H "$JSON" \
  -d '{"plantId":1,"yearMonth":"2026-10"}' | jq .data
# → { "createdCount": 22, "workingDayCount": 22, "totalQty": 3000.000 }
```

> "월 3,000대를 가동일에 나눕니다. **반올림 정책을 쓰지 않습니다** — 정수 몫으로 깔고
> 나머지를 앞쪽 가동일에 하나씩 얹습니다. 반올림하면 일별 합계가 3,000이 안 됩니다."

`totalQty`가 정확히 3,000인 것을 짚는다. 10월 22가동일, 일 136~137대다.

**분배는 10월로 하고 확정하지 않는다.** 9월에 3,000대를 깔고 MRP를 돌리면 BOLT-M8이
소요일마다 한 줄씩 22줄로 나오고, 날마다 두 레벨의 소요가 섞여 2:00의 "두 줄"이 사라진다.
분배로 만든 계획은 DRAFT이고 MRP는 확정 계획만 읽으므로 10월 분배는 계산에 끼지 않는다.

MRP가 계산할 계획은 **9/15 FG-A 100대 한 건**이다. 라인을 지정해 등록하고 확정한다.

```bash
PLAN=$(curl -s -X POST "$API/production-plans" -H "$JSON" \
  -d '{"plantId":1,"lineId":1,"itemId":1001,"planDate":"2026-09-15","plannedQty":100}' \
  | jq .data.productionPlanId)
curl -s -X POST "$API/production-plans/$PLAN/confirm" | jq .data.status
# → "CONFIRMED"
```

> "확정합니다. **확정하는 순간 MRP가 뒤에서 뜹니다** — 이건 1:30에서 다시 봅니다."

- 라인을 등록 시점에 지정한다. 생산순서는 **확정된 계획 중 라인이 있는 것만** 읽는다 —
  라인 없이 확정하면 0:50에서 그 계획이 빠지고 경고 로그만 남는다
- 9/15 라인 합계는 190대(시드 90 + 100)로 CAPA 500 안이라 경고가 나오지 않는다

---

## 0:50 — 생산순서 (40초)

시드가 9/10~9/15에 다른 색의 완제품 11건(FG-B~F, 각 30대)을 확정해 두었다. 방금 확정한
FG-A까지 9/15 이전 확정 계획이 12건이다.

```bash
curl -s -X POST "$API/production-orders/generate" -H "$JSON" \
  -d '{"plantId":1,"planDate":"2026-09-15"}' | jq '.data.lines'
```

```json
[{ "lineId": 1, "orderCount": 12,
   "setupChanges": 3, "baselineSetupChanges": 11,
   "reductionPercent": 72, "pulledForward": 5 }]
```

> "납기 순서(EDD)와 셋업 그룹핑은 서로 반대로 당깁니다. 납기만 지키면 색이 매번 바뀌고,
> 색만 묶으면 납기를 놓칩니다. 앞에서 5개까지만 같은 색을 당겨오게 제한했습니다.
>
> **중요한 건 오른쪽 두 숫자입니다.** 11을 3으로 줄였다는 기준선이 있고, 그 대가로 5건을
> 앞당겼다는 것도 같이 나옵니다. 절감만 보여주고 양보를 숨기면 절반만 말하는 겁니다."

실제 순서는 빨강 2 → 파랑 4 → 흰색 4 → 빨강 2다. **9/10 납기 흰색(FG-F)이 7번째로
밀린다** — 양보가 어디에 떨어졌는지 짚을 수 있다.

---

## 1:30 — MRP 실행 (30초)

> "생산계획을 확정하는 순간 **MRP는 이미 한 번 돌았습니다.** 확정 이벤트를 scm이
> 커밋 이후에 받아서 접수합니다. 여기서 수동으로 한 번 더 도는 건 재계산이고,
> **새 회차가 생깁니다** — 결과를 덮어쓰지 않는 이유가 어제 계획과 비교하기 위해서입니다."

```bash
curl -s "$API/mrp/executions" | jq '.data | length'
# → 1  (0:20의 확정이 띄운 회차. 빈 DB 기준 — 시드를 다시 넣어도 지난 회차는 남는다)

RUN=$(curl -s -X POST "$API/mrp/run" -H "$JSON" \
  -d "{\"productionPlanId\":$PLAN,\"targetFrom\":\"2026-09-01\",\"targetTo\":\"2026-09-30\"}")
JOB=$(jq .data.jobExecutionId <<<"$RUN"); MRP=$(jq .data.mrpPlanId <<<"$RUN")
# → 202 { "jobExecutionId": 2, "mrpPlanId": 2, "status": "STARTING" }

./scripts/wait-job.sh "$JOB"
```

> "202로 접수만 하고 즉시 반환합니다. 10만 품목 계산이 HTTP 응답 시간 안에 끝날 리
> 없으니까요. 진행은 배치 상태 API로 봅니다."

```bash
curl -s "$API/batch/jobs/$JOB" | jq '.data | {status, durationMillis, writeCount, skipCount}'
# → { "status": "COMPLETED", "durationMillis": 266, "writeCount": 16, "skipCount": 0 }
```

---

## 2:00 — 결과와 검산 (40초) ★ 하이라이트

```bash
curl -s "$API/mrp/results?mrpPlanId=$MRP&itemType=ROH" \
  | jq '.data.content[] | {mrpResultId, itemCode, requireDate, netRequirement, plannedOrderQty}'
```

**BOLT-M8이 두 줄로 나온다.** 이걸 짚는 것이 이 데모의 핵심이다.

| 소요일 | 총소요 | 왜 | 순소요 | 발주 |
|---|---|---|---|---|
| 9/8 | 1,200 | SA-ENGINE 착수일. 엔진 100대 × 12 | 924 | 1,000 |
| 9/10 | 400 | FG-A 착수일. 완제품 100대 × 4 | 332 | 500 |

> "두 줄인 게 맞습니다. **필요 시점이 다르니까요.** 합쳐서 1,600개를 9/10에 발주하면
> 9/8에 필요한 1,200개가 이틀 늦습니다. 그래서 결과 테이블 키가 (품목, 소요일)입니다.
>
> 날짜가 갈려도 총량 1,600은 보존됩니다. 이게 Low-Level Code가 하는 일입니다 —
> **레벨 2까지 기다렸다가 계산합니다.**"

상세를 연다. `mrpResultId`는 위 응답의 BOLT-M8 두 줄 것을 쓴다.

```bash
curl -s "$API/mrp/results/$BOLT_0908" | jq '.data.calculation'
curl -s "$API/mrp/results/$BOLT_0910" | jq '.data.calculation'
```

> "순소요량만 저장하면 MRP가 블랙박스가 됩니다. 총소요·스크랩반영·재고·입고예정·안전재고를
> 전부 컬럼으로 남겨서 **이 한 줄만 보고 검산이 됩니다.**"

화면에서 직접 뺄셈해 보인다: `scrapAdjusted − projectedOnHand − scheduledReceipt + safetyStock = netRequirement`

| | scrapAdjusted | projectedOnHand | scheduledReceipt | safetyStock | netRequirement |
|---|---|---|---|---|---|
| 9/8 | 1,224 | 300 | 200 | 200 | **924** |
| 9/10 | 408 | 276 | 0 | 200 | **332** |

**`onHand`가 아니라 `projectedOnHand`로 뺀다.** 9/10 줄의 `onHand`는 여전히 300이지만
`projectedOnHand`는 276이다 — 9/8이 쓰고 남긴 재고다. 300 + 입고 200 + 발주 1,000 − 1,224 = 276.
FOQ 500 단위로 올려 발주한 잉여가 다음 소요일로 넘어간 것이다. `onHand`로 빼면 숫자가 안 맞는다.

> "재고 300이 첫날 한 번 쓰이고, 남은 것이 다음 날로 넘어갑니다. 날마다 300을 새로 빼면
> 같은 재고를 소요일마다 다시 쓰는 셈입니다 — 실제로 그렇게 짜여 있던 것을 돌려보고 잡았습니다."

9/7 도착 입고예정 200은 9/8 줄에만 잡힌다. 소요일 **전날까지** 도착하는 것만 차감한다.

---

## 2:40 — Pegging (20초)

```bash
curl -s "$API/mrp/results/$BOLT_0908/pegging" | jq '.data.pegging'
curl -s "$API/mrp/results/$BOLT_0910/pegging" | jq '.data.pegging'
```

```json
[{ "sourceType": "MRP", "parentItemId": 2001, "qty": 1224.000,
   "path": ["FG-A", "SA-ENGINE", "BOLT-M8"] }]
[{ "sourceType": "MRP", "parentItemId": 1001, "qty": 408.000,
   "path": ["FG-A", "BOLT-M8"] }]
```

> "볼트를 왜 사는지가 여기 있습니다. 9/8 것은 엔진 경유, 9/10 것은 완제품 직결.
> **경로가 완제품까지 닿습니다.** 수량이 1,200·400이 아니라 1,224·408인 건 스크랩 2%를
> 얹은 값이라서입니다.
>
> 한 소요일에 여러 상위가 겹치면 기여 비율로 나눕니다. 상위 수량을 그대로 물려주면 근거가
> 조용히 틀립니다 — 이게 구현하다 실제로 잡은 결함 중 하나입니다."

---

## 2:55 — 위험도 (마무리)

```bash
curl -s "$API/supply-risks?riskLevel=HIGH" \
  | jq '.data.content[] | {itemCode, requireDate, orderReleaseDate, daysUntilRelease, escalated}'
```

> "기존 설계는 `(재고+발주잔량)/소요량` 비율이었습니다. 그 식엔 **시점이 없어서**
> 계획자가 실제로 묻는 질문 — *지금 발주해도 늦나?* — 에 답하지 못합니다.
>
> 리드타임을 역산한 발주 착수일과 오늘을 비교합니다. `daysUntilRelease`가 음수면 이미
> 늦었다는 뜻입니다. `escalated`는 **계획을 세운 뒤 상황이 나빠진 것**을 표시합니다 —
> 저장값만 보여줬으면 못 짚습니다."

**9월 날짜로는 전부 HIGH다.** 9/18 리허설에서 발주 착수일(9/1~9/10)이 모두 지나 있었다.
`escalated`도 전부 `false`다 — 방금 돌린 회차라 저장된 위험도와 오늘 판정이 같다.
LOW·MEDIUM을 섞어 보이려면 FG-A 계획일을 촬영일 뒤로 옮겨야 하는데, 그러면 위 숫자의
날짜가 전부 바뀌므로 촬영일이 정해진 뒤 한 번에 옮긴다.

---

## 리허설 체크리스트

**실제로 돌려보면 막히는 지점이 나온다.** 영상 전에 최소 2회 완주할 것.

**2026-09-18 2회 완주** — 빈 DB에서 한 번, 시드를 다시 넣은 같은 DB에서 한 번. 두 회차의
숫자가 같았고, 이 문서의 숫자는 그 값이다.
처음 돌렸을 때 대본대로는 0:50이 `orderCount: 0`(라인·확정 없음), 셋업 0 → 0(색이 하나뿐),
2:00의 BOLT-M8이 22줄(9월 3,000대 분배)이었다. 그래서 흐름과 시드를 지금 모양으로 바꿨다.

- [ ] 시드 출력의 BOLT-M8 두 행(FG-A ×4, SA-ENGINE ×12)과 기대 총소요 1,600
- [ ] BOLT-M8이 정말 두 레벨에 있는가 (`/boms/1001/explode`)
- [ ] 0:50이 12건 · 11 → 3 · 5건인가 — 아니면 앞선 리허설의 확정 계획이 남아 있다.
      시드를 다시 넣으면 데모 품목의 계획·오더·수요가 지워진다
- [ ] MRP 결과에서 BOLT-M8이 **두 줄**(9/8, 9/10)로 나오는가
- [ ] 두 줄의 총소요 합이 1,600인가
- [ ] Pegging `path`가 품목 코드로 풀려 나오는가 (ID가 그대로 나오면 품목 조회 실패)
- [ ] 위험도가 촬영일 기준으로 의도한 모양인가 — 9월 날짜 그대로면 전부 HIGH다
- [ ] `wait-job.sh`가 30초 안에 끝나는가 (리허설 266ms)
- [ ] **확정 시 자동 트리거로 회차가 이미 하나 생겼는가** — `GET /mrp/executions`로 확인.
      2:00에서는 1:30에서 받은 `$MRP`(수동 회차)를 쓴다.
      자동 트리거를 끄려면 `madp.scm.mrp.auto-trigger.enabled=false`

## 하지 말 것

- **CRUD 화면을 순서대로 보여주지 않는다.** 3분 중 2분을 품목 등록에 쓰면 남는 게 없다
- **"동작합니다"로 끝내지 않는다.** 무엇이 어려운 문제였고 왜 그렇게 풀었는지가 내용이다
- **숫자를 눈대중으로 넘기지 않는다.** 1,600과 400/1,200을 화면에서 직접 짚는다
