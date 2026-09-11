-- MRP 결과에 버킷별 예상 가용재고를 남긴다.
--
-- 순소요는 이제 버킷을 따라 재고를 이월해서 계산한다. 앞 버킷에서 쓰고 남은 재고(로트
-- 반올림 잉여 포함)가 다음 버킷의 출발점이다. 예전에는 버킷마다 현재고를 새로 빼서, 같은
-- 재고가 버킷 수만큼 쓰였다.
--
-- on_hand의 뜻은 바꾸지 않는다. 회차 시작 시점의 현재고이고, 위험도가 안전재고 미달을
-- 판정할 때 쓴다(SupplyRiskQueryDsl). 이월된 값은 새 컬럼에 둔다 — 한 행으로 검산되려면
-- 순소요에 실제로 들어간 값이 행에 있어야 한다.
--
--   net_requirement = scrap_adjusted − projected_on_hand − scheduled_receipt + safety_stock
--
-- 기존 행은 옛 계산에서 버킷마다 현재고를 그대로 썼으므로 on_hand가 곧 그 값이다.

ALTER TABLE scm_db.mrp_result ADD COLUMN projected_on_hand NUMERIC(15,3);

UPDATE scm_db.mrp_result SET projected_on_hand = on_hand;

ALTER TABLE scm_db.mrp_result ALTER COLUMN projected_on_hand SET NOT NULL;
