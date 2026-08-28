-- 빠져 있던 인덱스와, 8/27에 새로 생긴 조회 경로용 인덱스.
--
-- ERD가 명시했는데 엔티티에 반영되지 않았던 것이 4개다. 그중 BOM 두 개는
-- MRP가 매 회차 타는 경로여서 없으면 전개 때마다 풀스캔이 난다.

-- ── ERD에 있었으나 빠져 있던 것 ─────────────────────────────────────────────

-- 품목 목록 조회의 주 경로. 논리 삭제 필터가 항상 붙으므로 함께 넣는다
CREATE INDEX IF NOT EXISTS idx_item_type_plant
    ON master_db.item (item_type, plant_id, is_deleted);

CREATE INDEX IF NOT EXISTS idx_item_name
    ON master_db.item (name);

-- 정전개. MRP가 findAllComponents()로 매 회차 읽는다
CREATE INDEX IF NOT EXISTS idx_bom_parent
    ON master_db.bom (parent_item_id, is_active);

-- 역전개(Where-used). 없으면 단종 영향도 조회가 BOM 전체 풀스캔이다
CREATE INDEX IF NOT EXISTS idx_bom_child
    ON master_db.bom (child_item_id, is_active);

-- ── 8/27 이후 새로 생긴 조회 경로 ───────────────────────────────────────────

-- 품목을 가리지 않고 날짜로만 훑는다. idx_sr_item_date는 선두가 item_id라
-- 이 스캔에 쓰이지 않는다
CREATE INDEX IF NOT EXISTS idx_sr_date
    ON scm_db.scheduled_receipt (expected_date);

-- findLatestFinished(). status를 부등호로 걸러 최신 하나를 집으므로
-- status 선두 인덱스로는 탐색이 되지 않는다 — 정렬만 인덱스로 해결한다
CREATE INDEX IF NOT EXISTS idx_mrp_plan_started
    ON scm_db.mrp_plan (started_at);

-- 위험도 판정의 핵심 조건("발주일 < 오늘").
-- idx_mrp_result_release는 선두가 order_type이고 PostgreSQL은 skip scan을
-- 하지 않으므로, order_type을 지정하지 않는 이 조회에는 쓰이지 않는다
CREATE INDEX IF NOT EXISTS idx_mrp_result_release_date
    ON scm_db.mrp_result (mrp_plan_id, order_release_date);
