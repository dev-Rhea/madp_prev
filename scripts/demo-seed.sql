-- 시연용 데이터. API 명세서 4.1의 예시 구조를 그대로 만든다.
--
-- ── 이 시드의 요점 ────────────────────────────────────────────────────────
-- BOLT-M8이 레벨 1(완제품 직결 ×4)과 레벨 2(엔진 경유 ×12)에 동시에 등장한다.
-- Low-Level Code 없이 계산하면 레벨 1에서 400개로 확정되고 레벨 2의 1,200개를
-- 놓친다 — 예외도 에러도 없이 조용히.
--
--   FG-A
--    ├─ SA-ENGINE ×1
--    │   ├─ RM-BLOCK ×1
--    │   └─ BOLT-M8  ×12    ← 레벨 2
--    └─ BOLT-M8  ×4         ← 레벨 1
--
-- 더미 데이터 시더(10만 품목)와 달리 손으로 짠 이유는 데모에서 **짚어 보일 수 있는
-- 숫자**가 필요하기 때문이다. 무작위 BOM에서는 1,600이라는 값이 나오지 않는다.

BEGIN;

-- 기존 시연 데이터를 지운다. 두 번 돌리면 UNIQUE 위반이 나기 때문이다.
-- 계획·오더·수요도 지운다 — 남아 있으면 다음 리허설의 생산순서와 MRP에 섞인다
DELETE FROM production_db.production_order WHERE item_id BETWEEN 1001 AND 3002;
DELETE FROM production_db.production_plan  WHERE item_id BETWEEN 1001 AND 3002;
DELETE FROM demand_db.demand_plan          WHERE item_id BETWEEN 1001 AND 3002;
DELETE FROM master_db.bom  WHERE parent_item_id BETWEEN 1001 AND 3002;
DELETE FROM master_db.item WHERE item_id       BETWEEN 1001 AND 3002;

-- ── 공장 · 라인 ──────────────────────────────────────────────────────────
INSERT INTO master_db.plant (plant_id, plant_code, name, timezone, is_active,
                             created_at, created_by, updated_at, updated_by)
VALUES (1, 'PLANT-1', '1공장', 'Asia/Seoul', true, now(), 'DEMO', now(), 'DEMO')
ON CONFLICT (plant_id) DO NOTHING;

INSERT INTO master_db.line (line_id, plant_id, line_code, name, daily_capacity,
                            setup_group, is_active,
                            created_at, created_by, updated_at, updated_by)
VALUES (1, 1, 'LINE-A', '조립 1라인', 500, NULL, true,
        now(), 'DEMO', now(), 'DEMO')
ON CONFLICT (line_id) DO NOTHING;

-- ── 가동 캘린더 (2026년 8~10월, 주말만 비가동) ───────────────────────────
-- 미등록 구간이 있으면 리드타임 역산이 ERR_PP_006으로 끊긴다. 넉넉히 깐다
INSERT INTO master_db.production_calendar
    (plant_id, calendar_date, is_working_day, shift, day_type,
     created_at, created_by, updated_at, updated_by)
SELECT 1,
       d::date,
       EXTRACT(ISODOW FROM d) < 6,
       1,
       CASE WHEN EXTRACT(ISODOW FROM d) < 6 THEN 'WORKING' ELSE 'WEEKEND' END,
       now(), 'DEMO', now(), 'DEMO'
FROM generate_series(DATE '2026-08-01', DATE '2026-10-31', INTERVAL '1 day') AS d
ON CONFLICT (plant_id, calendar_date) DO NOTHING;

-- ── 품목 ─────────────────────────────────────────────────────────────────
-- setup_group이 생산순서 데모의 재료다. 같은 색끼리 묶이는 것을 보여준다
INSERT INTO master_db.item
    (item_id, item_code, name, item_type, unit, plant_id, lead_time_days,
     lot_sizing_policy, lot_size, moq, rounding_value, safety_stock, setup_group,
     version, is_deleted, created_at, created_by, updated_at, updated_by)
VALUES
    -- 완제품. 리드타임 3가동일 (WO)
    (1001, 'FG-A', '완제품 A', 'FERT', 'EA', 1, 3,
     'L4L', NULL, NULL, NULL, 0, 'PAINT-RED', 0, false,
     now(), 'DEMO', now(), 'DEMO'),

    -- 반제품. 리드타임 2가동일 (WO)
    (2001, 'SA-ENGINE', '엔진 조립품', 'HALB', 'EA', 1, 2,
     'L4L', NULL, NULL, NULL, 0, NULL, 0, false,
     now(), 'DEMO', now(), 'DEMO'),

    -- 원자재. 리드타임 5달력일 (PO)
    (3001, 'RM-BLOCK', '실린더 블록', 'ROH', 'EA', 1, 5,
     'L4L', NULL, NULL, NULL, 0, NULL, 0, false,
     now(), 'DEMO', now(), 'DEMO'),

    -- ★ 두 레벨에 등장하는 볼트. FOQ 500 + 안전재고 200으로 계산을 풍성하게
    (3002, 'BOLT-M8', '볼트 M8', 'ROH', 'EA', 1, 7,
     'FOQ', 500, 100, NULL, 200, NULL, 0, false,
     now(), 'DEMO', now(), 'DEMO'),

    -- 생산순서 데모용 완제품. BOM이 없어 MRP의 BOLT-M8 숫자에 끼어들지 않는다.
    -- 색(setup_group)만 다르다 — FG-A(빨강)와 함께 빨강·파랑·흰색이 번갈아 나오게 한다
    (1002, 'FG-B', '완제품 B', 'FERT', 'EA', 1, 1,
     'L4L', NULL, NULL, NULL, 0, 'PAINT-BLUE', 0, false, now(), 'DEMO', now(), 'DEMO'),
    (1003, 'FG-C', '완제품 C', 'FERT', 'EA', 1, 1,
     'L4L', NULL, NULL, NULL, 0, 'PAINT-WHITE', 0, false, now(), 'DEMO', now(), 'DEMO'),
    (1004, 'FG-D', '완제품 D', 'FERT', 'EA', 1, 1,
     'L4L', NULL, NULL, NULL, 0, 'PAINT-RED', 0, false, now(), 'DEMO', now(), 'DEMO'),
    (1005, 'FG-E', '완제품 E', 'FERT', 'EA', 1, 1,
     'L4L', NULL, NULL, NULL, 0, 'PAINT-BLUE', 0, false, now(), 'DEMO', now(), 'DEMO'),
    (1006, 'FG-F', '완제품 F', 'FERT', 'EA', 1, 1,
     'L4L', NULL, NULL, NULL, 0, 'PAINT-WHITE', 0, false, now(), 'DEMO', now(), 'DEMO');

-- ── BOM ──────────────────────────────────────────────────────────────────
INSERT INTO master_db.bom
    (bom_id, parent_item_id, child_item_id, qty_per_unit, unit, scrap_rate, seq,
     effective_from, effective_to, is_active,
     created_at, created_by, updated_at, updated_by)
VALUES
    -- 레벨 1
    (1, 1001, 2001,  1, 'EA', 0.00, 1, DATE '2020-01-01', DATE '9999-12-31', true,
     now(), 'DEMO', now(), 'DEMO'),
    -- ★ 레벨 1의 볼트 ×4
    (2, 1001, 3002,  4, 'EA', 0.02, 2, DATE '2020-01-01', DATE '9999-12-31', true,
     now(), 'DEMO', now(), 'DEMO'),

    -- 레벨 2
    (3, 2001, 3001,  1, 'EA', 0.00, 1, DATE '2020-01-01', DATE '9999-12-31', true,
     now(), 'DEMO', now(), 'DEMO'),
    -- ★ 레벨 2의 볼트 ×12 — 같은 품목이 다른 레벨에
    (4, 2001, 3002, 12, 'EA', 0.02, 2, DATE '2020-01-01', DATE '9999-12-31', true,
     now(), 'DEMO', now(), 'DEMO');

-- ── 재고 · 입고예정 ───────────────────────────────────────────────────────
-- 볼트에만 재고를 둔다. 순소요 계산에서 차감되는 것을 보여주기 위해서다
INSERT INTO scm_db.inventory
    (item_id, warehouse_id, on_hand_qty, allocated_qty, on_order_qty, as_of_date,
     created_at, created_by, updated_at, updated_by)
VALUES (3002, 1, 300, 0, 0, DATE '2026-09-01', now(), 'DEMO', now(), 'DEMO')
ON CONFLICT (item_id, warehouse_id) DO UPDATE SET on_hand_qty = EXCLUDED.on_hand_qty;

-- 9/7 도착 — 9/8 소요일보다 하루 앞서므로 차감된다.
-- 하루만 늦었어도 차감되지 않는다는 것을 데모에서 짚을 수 있다
INSERT INTO scm_db.scheduled_receipt
    (receipt_id, item_id, expected_date, qty, source_type, source_ref,
     created_at, created_by, updated_at, updated_by)
VALUES (1, 3002, DATE '2026-09-07', 200, 'PO', 'DEMO-PO-1',
        now(), 'DEMO', now(), 'DEMO')
ON CONFLICT (receipt_id) DO NOTHING;

-- ── 생산순서 데모용 확정 계획 (조립 1라인) ─────────────────────────────────
-- 납기 순(EDD)으로 세우면 색이 거의 매번 바뀌도록 짰다. 9/15에는 데모 중 등록하는
-- FG-A 100대가 더해져 9/15까지 12건이 된다. 하루 합계는 CAPA 500을 넘지 않는다.
-- API가 아니라 SQL로 확정하므로 확정 이벤트가 없다 — MRP 자동 실행도 없다
INSERT INTO production_db.production_plan
    (plant_id, line_id, item_id, plan_date, planned_qty, status, confirmed_at, version,
     created_at, created_by, updated_at, updated_by)
SELECT 1, 1, item_id, plan_date, 30, 'CONFIRMED', now(), 0, now(), 'DEMO', now(), 'DEMO'
FROM (VALUES (1004, DATE '2026-09-10'), (1005, DATE '2026-09-10'), (1006, DATE '2026-09-10'),
             (1002, DATE '2026-09-11'), (1003, DATE '2026-09-11'), (1004, DATE '2026-09-11'),
             (1005, DATE '2026-09-14'), (1006, DATE '2026-09-14'),
             (1002, DATE '2026-09-15'), (1003, DATE '2026-09-15'), (1004, DATE '2026-09-15'))
     AS p(item_id, plan_date);

-- ── ID 시퀀스 맞추기 ──────────────────────────────────────────────────────
-- 위에서 ID를 직접 넣었으므로 IDENTITY 시퀀스는 1에 머물러 있다. 그대로 두면 리허설 중
-- API로 BOM을 등록하는 순간 bom_id=1과 부딪혀 500이 난다 — 실제로 그랬다
SELECT setval(pg_get_serial_sequence('master_db.item', 'item_id'),
              (SELECT max(item_id) FROM master_db.item));
SELECT setval(pg_get_serial_sequence('master_db.bom', 'bom_id'),
              (SELECT max(bom_id) FROM master_db.bom));
SELECT setval(pg_get_serial_sequence('scm_db.scheduled_receipt', 'receipt_id'),
              (SELECT max(receipt_id) FROM scm_db.scheduled_receipt));

-- ── LLC 재계산 표시 ───────────────────────────────────────────────────────
-- 이미 LLC를 계산한 DB에 다시 넣을 때를 위한 것이다. 새 DB에는 LLC 행이 없어 이
-- UPDATE는 0행을 바꾼다 — 예전에는 그래서 재계산이 안 일어나고 MRP가 완제품 아래를
-- 전개하지 못했다. 지금은 MRP가 "BOM에 있는데 LLC가 없는 품목"을 보고 재계산한다
UPDATE scm_db.item_llc SET is_dirty = true;

COMMIT;

-- ── 검증 ─────────────────────────────────────────────────────────────────
\echo '════════ BOLT-M8이 두 레벨에 있는가 ════════'
SELECT b.parent_item_id, p.item_code AS parent, b.qty_per_unit
FROM master_db.bom b
JOIN master_db.item p ON p.item_id = b.parent_item_id
WHERE b.child_item_id = 3002 AND b.is_active
ORDER BY b.parent_item_id;
-- 두 행이 나와야 한다: FG-A ×4, SA-ENGINE ×12

\echo '════════ 기대 총소요 (완제품 100대 기준) ════════'
--   레벨 1: 100 × 4  =   400
--   레벨 2: 100 × 12 = 1,200   (엔진 100개를 거쳐)
--   합계            = 1,600   ← 소요일이 갈려도 이 총량은 보존된다
SELECT 100 * 4 AS via_fg_a, 100 * 12 AS via_engine, 100 * 4 + 100 * 12 AS total;
