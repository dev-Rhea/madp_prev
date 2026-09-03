-- 더미 데이터 검증 쿼리 (로컬 개발 환경 가이드 6장)
-- 적재 직후 실행해 눈으로 확인한다.
--
-- 여기 적힌 기대값("20% 내외" 등)은 SeedVerificationExpectationsTest가 고정한다.
-- 그 테스트가 통과하는 한 생성기는 이 비율을 낸다 - 따라서 쿼리 결과가 어긋났다면
-- 원인은 생성기가 아니라 적재 쪽이다(누락, 중복, 잘못된 spec).
--
-- 반대로 기대값 자체를 바꾸려면 그 테스트도 같이 고쳐야 한다.

-- 1) 순환이 없는지 — 재귀 깊이로 확인
--    생성기가 레벨을 먼저 할당하고 하위 레벨만 참조하므로 순환은 구조적으로 불가능하다.
--    이 쿼리는 그 전제가 실제 데이터에서도 지켜졌는지 보는 사후 확인이다.
--    기대: max_depth 가 레벨 수 - 1 (기본 4) 근처
WITH RECURSIVE tree AS (
    SELECT parent_item_id, child_item_id, 1 AS lvl,
           ARRAY[parent_item_id] AS path
    FROM master_db.bom
    WHERE is_active = true
    UNION ALL
    SELECT b.parent_item_id, b.child_item_id, t.lvl + 1,
           t.path || b.parent_item_id
    FROM master_db.bom b
    JOIN tree t ON b.parent_item_id = t.child_item_id
    WHERE NOT b.parent_item_id = ANY (t.path)   -- 순환 차단
      AND t.lvl < 10
      AND b.is_active = true
)
SELECT MAX(lvl) AS max_depth FROM tree;

-- 2) 다중 부모 자재가 있는지 — LLC 검증의 전제
--    기대: 여러 건. 하나도 없으면 LLC가 의미를 갖지 못한다
SELECT child_item_id, COUNT(DISTINCT parent_item_id) AS parents
FROM master_db.bom
WHERE is_active = true
GROUP BY child_item_id
HAVING COUNT(DISTINCT parent_item_id) > 3
ORDER BY parents DESC
LIMIT 10;

-- 3) 얕은 경로와 깊은 경로에 동시 등장하는 자재 — LLC가 필요한 바로 그 케이스
--    완제품(FERT)에 직접 물린 원자재(ROH)를 찾는다. 이 자재는 깊이 1과 깊이 4에 함께 나온다
--    기대: 20건 내외 (생성기가 명시적으로 심는다)
SELECT b.child_item_id, p.item_type AS parent_type, c.item_type AS child_type
FROM master_db.bom b
JOIN master_db.item p ON p.item_id = b.parent_item_id
JOIN master_db.item c ON c.item_id = b.child_item_id
WHERE b.is_active = true
  AND p.item_type = 'FERT'
  AND c.item_type = 'ROH'
ORDER BY b.child_item_id
LIMIT 30;

-- 4) MRP가 실제로 결과를 낼 조건인지 — 재고 0인 행
--    기대: 전체의 20% 내외. 재고가 넉넉하면 순소요량이 전부 0이 되어 결과가 비어버린다
--
--    NULLIF로 감싼 이유 - 적재가 안 된 상태에서 이 스크립트를 돌리면 COUNT(*)가 0이라
--    division by zero로 죽는다. ON_ERROR_STOP과 겹치면 뒤의 5~7번이 아예 실행되지
--    않아서, "데이터가 없다"는 사실 대신 엉뚱한 오류만 보게 된다
SELECT COUNT(*) FILTER (WHERE on_hand_qty = 0) AS zero_stock,
       COUNT(*)                                 AS total,
       ROUND(100.0 * COUNT(*) FILTER (WHERE on_hand_qty = 0)
             / NULLIF(COUNT(*), 0), 1)          AS pct
FROM scm_db.inventory;

-- 5) 예외 경로가 실제로 발생할 데이터인지
--    기대: null_lead_time 약 2%, long_lead_time 약 10%
SELECT COUNT(*) FILTER (WHERE lead_time_days IS NULL)  AS null_lead_time,   -- ERR_SC_904
       COUNT(*) FILTER (WHERE lead_time_days >= 30)    AS long_lead_time,   -- ERR_SC_901
       COUNT(*) FILTER (WHERE moq IS NOT NULL)         AS with_moq,         -- Lot Sizing
       COUNT(*)                                        AS total
FROM master_db.item
WHERE is_deleted = false;

-- 6) 스크랩률이 반영될 BOM 비율
--    기대: 40% 내외. 전부 0이면 스크랩 계산이 검증되지 않는다
SELECT COUNT(*) FILTER (WHERE scrap_rate > 0) AS with_scrap,
       COUNT(*)                                AS total
FROM master_db.bom
WHERE is_active = true;

-- 7) 레벨별 품목 분포 — 생성 사양과 대조
SELECT item_type, COUNT(*) AS cnt
FROM master_db.item
WHERE is_deleted = false
GROUP BY item_type
ORDER BY item_type;
