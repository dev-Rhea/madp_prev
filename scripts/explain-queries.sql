-- 인덱스 Before/After 측정.
--
--   psql -d madp -v plan=1 -v item=94248 -f scripts/explain-queries.sql
--
-- ── item 은 상위가 있는 품목이어야 한다 ────────────────────────────────────
-- 역전개는 :item 의 부모를 찾는다. 완제품을 넣으면 부모가 없어 rows=0 이 되고,
-- 계획은 초록인데 아무것도 재지 않은 상태가 된다. 기본값이던 1001 이 그랬다 --
-- 시드의 1..2000 은 레벨 0(FERT)이라 부모가 없다. 아래로 확인하고 고른다.
--
--   SELECT child_item_id, count(*) FROM master_db.bom WHERE is_active
--   GROUP BY 1 ORDER BY 2 DESC LIMIT 5;
--
-- ── 순서를 지킨다 ──────────────────────────────────────────────────────────
--   1. ANALYZE            통계가 낡으면 플래너가 엉뚱한 계획을 고른다
--   2. 워밍업 1회          첫 실행은 디스크에서 읽어 온다. 그 값을 Before로 쓰면
--                         인덱스 효과가 아니라 캐시 효과를 재게 된다
--   3. 3회 측정 → 중간값
--
-- ── BUFFERS를 반드시 켠다 ──────────────────────────────────────────────────
-- 시간만 적으면 "캐시 덕분 아니냐"는 반문에 답할 수 없다. shared read가 줄어든
-- 것은 캐시가 아니라 실제로 읽을 블록이 줄었다는 뜻이다. 인덱스가 일했다는
-- 유일한 직접 증거다.

\timing on
\set ON_ERROR_STOP on

ANALYZE master_db.item;
ANALYZE master_db.bom;
ANALYZE scm_db.mrp_result;
ANALYZE scm_db.scheduled_receipt;
ANALYZE scm_db.mrp_plan;

\echo '════════ 1. BOM 정전개 — idx_bom_parent ════════'
-- MRP가 매 회차 타는 경로. 인덱스가 없으면 BOM 전체 풀스캔이다.
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT parent_item_id, child_item_id, qty_per_unit, scrap_rate
FROM master_db.bom
WHERE is_active = true
ORDER BY parent_item_id, seq;

\echo '════════ 2. BOM 역전개(Where-used) — idx_bom_child ════════'
-- 단종 영향도 조회. ERD가 "없으면 풀스캔"이라고 못박은 그 쿼리다.
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT parent_item_id
FROM master_db.bom
WHERE child_item_id = :item AND is_active = true;

\echo '════════ 3. 품목 목록 — idx_item_type_plant ════════'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT item_id, item_code, name
FROM master_db.item
WHERE item_type = 'ROH' AND plant_id = 1 AND is_deleted = false
LIMIT 20;

\echo '════════ 4. MRP 결과 커서 페이징 — idx_mrp_result_cursor ════════'
-- 커서가 인덱스를 못 타면 커서 페이징을 쓰는 의미가 없다.
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT mrp_result_id, item_id, require_date, net_requirement
FROM scm_db.mrp_result
WHERE mrp_plan_id = :plan
  AND (require_date, mrp_result_id) > (DATE '2026-09-10', 0)
ORDER BY require_date, mrp_result_id
LIMIT 100;

\echo '════════ 5. 위험도 — idx_mrp_result_release_date ════════'
-- HIGH 판정의 핵심 조건. idx_mrp_result_release는 선두가 order_type이라
-- order_type을 지정하지 않는 이 조회에는 쓰이지 않는다.
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT mrp_result_id, item_id, order_release_date
FROM scm_db.mrp_result
WHERE mrp_plan_id = :plan AND order_release_date < CURRENT_DATE
LIMIT 20;

\echo '════════ 6. 입고예정 일괄 조회 — idx_sr_date ════════'
-- 8/27에 생긴 경로. 품목을 가리지 않고 날짜로만 훑는다.
-- idx_sr_item_date는 선두가 item_id라 여기에 쓰이지 않는다.
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT receipt_id, item_id, expected_date, qty
FROM scm_db.scheduled_receipt
WHERE expected_date < DATE '2026-09-30'
ORDER BY item_id, expected_date;

\echo '════════ 7. 최근 완료 회차 — idx_mrp_plan_started ════════'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT mrp_plan_id
FROM scm_db.mrp_plan
WHERE status NOT IN ('RUNNING', 'FAILED')
ORDER BY started_at DESC, mrp_plan_id DESC
LIMIT 1;

\echo '════════ 인덱스 사용 통계 ════════'
-- idx_scan이 0인 인덱스는 아무도 쓰지 않는다는 뜻이다.
-- 쓰지 않는 인덱스는 insert를 느리게 할 뿐이므로 지워야 한다.
SELECT schemaname, relname, indexrelname, idx_scan,
       pg_size_pretty(pg_relation_size(indexrelid)) AS size
FROM pg_stat_user_indexes
WHERE schemaname IN ('master_db', 'scm_db', 'production_db', 'demand_db')
ORDER BY idx_scan, indexrelname;
