# 데모 시나리오 — 3분

수요계획 → 생산계획 → 생산순서 → MRP → Pegging → 위험도.

**이 데모의 목적은 "동작한다"를 보여주는 게 아니다.** CRUD가 도는 것은 아무도 궁금해하지
않는다. 보여줄 것은 하나다 — **BOLT-M8이 BOM 두 레벨에 동시에 등장하고, 그 소요가 제대로
합산되며, 왜 그 수량인지 역추적된다.**

## 준비

```bash
./scripts/demo-seed.sh                              # 시연용 데이터
./gradlew bootRun --args='--spring.profiles.active=local'
```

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
# 9월 FG-A 3,000대
curl -X POST "$API/demand-plans" -d '{...}'
curl -X POST "$API/demand-plans/1/confirm"

# 월 → 일 분배 (가동일 기준)
curl -X POST "$API/production-plans/explode" -d '{"plantId":1,"yearMonth":"2026-09"}'
```

> "월 3,000대를 가동일에 나눕니다. **반올림 정책을 쓰지 않습니다** — 정수 몫으로 깔고
> 나머지를 앞쪽 가동일에 하나씩 얹습니다. 반올림하면 일별 합계가 3,000이 안 됩니다."

일별 합계가 정확히 3,000인 것을 보여준다.

**분배만 하고 넘어가면 0:50에서 `orderCount: 0`이 나온다.** 분배로 만든 계획은 DRAFT이고
라인이 비어 있다. 라인은 능력 검토 뒤 계획자가 정하는 값이라 분배가 채우지 않는다.
생산순서는 **확정된 계획 중 라인이 있는 것만** 읽고, 라인 없는 계획은 경고 로그만 남기고
건너뛴다. 그래서 여기서 라인을 배정하고 확정까지 한다.

```bash
# 9월 DRAFT 계획 전부 → 조립 1라인(LINE-A) 배정 → 확정
curl -s "$API/production-plans?plantId=1&from=2026-09-01&to=2026-09-30&status=DRAFT&size=100" \
  | jq -c '.data.content[] | {id: .productionPlanId, qty: .plannedQty}' \
  | while read -r plan; do
      id=$(jq -r .id <<<"$plan"); qty=$(jq -r .qty <<<"$plan")
      curl -s -X PUT "$API/production-plans/$id" -d "{\"lineId\":1,\"plannedQty\":$qty}" > /dev/null
      curl -s -X POST "$API/production-plans/$id/confirm" > /dev/null
    done
```

> "라인을 배정하고 확정합니다. **확정하는 순간 MRP가 뒤에서 뜹니다** — 이건 1:30에서 다시 봅니다."

- `PUT`은 `plannedQty`가 필수라 분배된 수량을 그대로 돌려 보낸다. 빼면 400이다
- 라인 CAPA는 500이고 일 수량은 140대 수준이라 CAPA 경고는 나오지 않는다
- 첫 확정이 MRP를 띄우고 나머지 확정은 락에 막혀 합쳐진다(`ERR_SC_062`, 로그만 남음).
  첫 회차가 확정 목록을 읽은 뒤에 확정된 계획은 그 회차에 빠질 수 있다 —
  1:30의 수동 재실행이 전부 반영된 회차다. **2:00에서는 수동 회차의 `mrpPlanId`를 쓴다**

---

## 0:50 — 생산순서 (40초)

```bash
curl -X POST "$API/production-orders/generate" -d '{"plantId":1,"planDate":"2026-09-15"}'
```

응답의 `lines[]`를 짚는다.

```json
{ "lineId": 1, "orderCount": 12,
  "setupChanges": 3, "baselineSetupChanges": 9,
  "reductionPercent": 66, "pulledForward": 4 }
```

> "납기 순서(EDD)와 셋업 그룹핑은 서로 반대로 당깁니다. 납기만 지키면 색이 매번 바뀌고,
> 색만 묶으면 납기를 놓칩니다. 앞에서 5개까지만 같은 색을 당겨오게 제한했습니다.
>
> **중요한 건 오른쪽 두 숫자입니다.** 9를 3으로 줄였다는 기준선이 있고, 그 대가로 4건을
> 앞당겼다는 것도 같이 나옵니다. 절감만 보여주고 양보를 숨기면 절반만 말하는 겁니다."

---

## 1:30 — MRP 실행 (30초)

> "생산계획을 확정하는 순간 **MRP는 이미 한 번 돌았습니다.** 확정 이벤트를 scm이
> 커밋 이후에 받아서 접수합니다. 여기서 수동으로 한 번 더 도는 건 재계산이고,
> **새 회차가 생깁니다** — 결과를 덮어쓰지 않는 이유가 어제 계획과 비교하기 위해서입니다."

```bash
curl -X POST "$API/mrp/run" -d '{"productionPlanId":1,"targetFrom":"2026-09-01","targetTo":"2026-09-30"}'
# → 202 { "jobExecutionId": 901, "mrpPlanId": 301, "status": "STARTING" }

./scripts/wait-job.sh 901
```

> "202로 접수만 하고 즉시 반환합니다. 10만 품목 계산이 HTTP 응답 시간 안에 끝날 리
> 없으니까요. 진행은 배치 상태 API로 봅니다."

```bash
curl "$API/batch/jobs/901" | jq '.data | {status, durationMillis, writeCount, skipCount}'
```

---

## 2:00 — 결과와 검산 (40초) ★ 하이라이트

```bash
curl "$API/mrp/results?mrpPlanId=301&itemType=ROH" | jq
```

**BOLT-M8이 두 줄로 나온다.** 이걸 짚는 것이 이 데모의 핵심이다.

| 소요일 | 총소요 | 왜 |
|---|---|---|
| 9/8 | 1,200 | SA-ENGINE 착수일. 엔진 100대 × 12 |
| 9/10 | 400 | FG-A 착수일. 완제품 100대 × 4 |

> "두 줄인 게 맞습니다. **필요 시점이 다르니까요.** 합쳐서 1,600개를 9/10에 발주하면
> 9/8에 필요한 1,200개가 이틀 늦습니다. 그래서 결과 테이블 키가 (품목, 소요일)입니다.
>
> 날짜가 갈려도 총량 1,600은 보존됩니다. 이게 Low-Level Code가 하는 일입니다 —
> **레벨 2까지 기다렸다가 계산합니다.**"

상세를 연다.

```bash
curl "$API/mrp/results/7001" | jq '.data.calculation'
```

> "순소요량만 저장하면 MRP가 블랙박스가 됩니다. 총소요·스크랩반영·재고·입고예정·안전재고를
> 전부 컬럼으로 남겨서 **이 한 줄만 보고 검산이 됩니다.**"

화면에서 직접 뺄셈해 보인다: `scrapAdjusted − projectedOnHand − scheduledReceipt + safetyStock = netRequirement`

**`onHand`가 아니라 `projectedOnHand`로 뺀다.** 재고는 소요일을 따라 이월되므로 두 번째
소요일부터는 두 값이 다르다 — `onHand`는 회차 시작 시점의 현재고이고, `projectedOnHand`는
앞 소요일이 쓰고 남긴(로트 잉여 포함) 재고다. `onHand`로 빼면 화면에서 숫자가 안 맞는다.

> "재고 300이 첫날 한 번 쓰이고, 남은 것이 다음 날로 넘어갑니다. 날마다 300을 새로 빼면
> 같은 재고를 여섯 번 쓰는 셈입니다 — 실제로 그렇게 짜여 있던 것을 돌려보고 잡았습니다."

---

## 2:40 — Pegging (20초)

```bash
curl "$API/mrp/results/7001/pegging" | jq
```

```json
{ "pegging": [
    { "sourceType": "PRODUCTION_PLAN", "sourceId": 2001, "qty": 400,   "path": ["FG-A"] },
    { "sourceType": "MRP", "sourceId": 6800, "qty": 1200, "path": ["FG-A", "SA-ENGINE"] }
]}
```

> "볼트 1,600개를 왜 사는지가 여기 있습니다. 400개는 완제품 직결, 1,200개는 엔진 경유.
> **경로가 생산계획까지 닿습니다.**
>
> 상위로 올라갈 때 기여 비율로 배분합니다. 상위 수량을 그대로 물려주면 근거가 조용히
> 틀립니다 — 이게 구현하다 실제로 잡은 결함 중 하나입니다."

---

## 2:55 — 위험도 (마무리)

```bash
curl "$API/supply-risks?riskLevel=HIGH" | jq
```

> "기존 설계는 `(재고+발주잔량)/소요량` 비율이었습니다. 그 식엔 **시점이 없어서**
> 계획자가 실제로 묻는 질문 — *지금 발주해도 늦나?* — 에 답하지 못합니다.
>
> 리드타임을 역산한 발주 착수일과 오늘을 비교합니다. `escalated: true`인 건은
> **계획을 세운 뒤 상황이 나빠진 것**입니다. 저장값만 보여줬으면 못 짚습니다."

---

## 리허설 체크리스트

**실제로 돌려보면 막히는 지점이 나온다.** 영상 전에 최소 2회 완주할 것.

- [ ] 시드 후 `seed-verification.sql`로 건수 확인
- [ ] BOLT-M8이 정말 두 레벨에 있는가 (`/boms/1001/explode`)
- [ ] 라인 배정·확정 뒤 9/15까지 계획이 전부 `CONFIRMED`이고 `lineId: 1`인가 —
      `GET /production-plans?plantId=1&to=2026-09-15&status=DRAFT`가 비어 있어야 한다.
      아니면 0:50에서 `orderCount: 0`이 나온다
- [ ] MRP 결과에서 BOLT-M8이 **두 줄**로 나오는가
- [ ] 두 줄의 총소요 합이 1,600인가
- [ ] Pegging `path`가 품목 코드로 풀려 나오는가 (ID가 그대로 나오면 품목 조회 실패)
- [ ] 위험도에 HIGH가 하나라도 나오는가 — 없으면 발주일이 전부 미래다.
      `targetFrom`을 당기거나 시연 날짜를 조정할 것
- [ ] `wait-job.sh`가 30초 안에 끝나는가
- [ ] **확정 시 자동 트리거로 회차가 이미 하나 생겼는가** — `GET /mrp/executions`로 확인.
      2:00 구간에서 조회할 `mrpPlanId`를 헷갈리지 않으려면 최신 회차를 써야 한다.
      자동 트리거를 끄려면 `madp.scm.mrp.auto-trigger.enabled=false`

## 하지 말 것

- **CRUD 화면을 순서대로 보여주지 않는다.** 3분 중 2분을 품목 등록에 쓰면 남는 게 없다
- **"동작합니다"로 끝내지 않는다.** 무엇이 어려운 문제였고 왜 그렇게 풀었는지가 내용이다
- **숫자를 눈대중으로 넘기지 않는다.** 1,600과 400/1,200을 화면에서 직접 짚는다
