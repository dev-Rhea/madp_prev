-- MSA ③ — scm의 기준정보 Read-Model. 품목과 BOM부터.
--
-- master가 내보내는 스냅샷 이벤트(master.item.snapshot, master.bom.snapshot)로만 채운다.
-- 이 테이블을 고치는 API는 없다. 비었거나 어긋났으면 master에 재발행을 요청한다
-- (POST /api/v1/scm/read-model/resync).
--
-- 컬럼 타입은 master_db와 같다. MRP가 포트를 이쪽으로 바꿔 읽어도 같은 값이어야 한다.

-- 품목. 삭제도 스냅샷으로 오므로 행을 지우지 않고 is_deleted로 남긴다.
-- version이 순서 역전 판정의 기준이다 (EventConsumerGuard)
CREATE TABLE scm_db.rm_item (
    item_id           BIGINT        PRIMARY KEY,
    version           BIGINT        NOT NULL,
    item_code         VARCHAR(50)   NOT NULL,
    name              VARCHAR(200),
    item_type         VARCHAR(10)   NOT NULL,
    unit              VARCHAR(10),
    plant_id          BIGINT,
    lead_time_days    INTEGER,
    lot_sizing_policy VARCHAR(10),
    lot_size          NUMERIC(15,3),
    poq_periods       INTEGER,
    moq               NUMERIC(15,3),
    rounding_value    NUMERIC(15,3),
    safety_stock      NUMERIC(15,3),
    setup_group       VARCHAR(50),
    is_deleted        BOOLEAN       NOT NULL,
    synced_at         TIMESTAMPTZ   NOT NULL
);

-- 활성 구성품만 담는다. 상위 품목 단위로 통째 교체된다
CREATE TABLE scm_db.rm_bom (
    parent_item_id BIGINT        NOT NULL,
    child_item_id  BIGINT        NOT NULL,
    qty_per_unit   NUMERIC(15,6) NOT NULL,
    scrap_rate     NUMERIC(5,4),
    seq            INTEGER       NOT NULL,
    PRIMARY KEY (parent_item_id, child_item_id)
);

-- 역전개(하위 → 상위). LLC 재계산과 결과 조회가 하위 품목으로 찾는다
CREATE INDEX idx_rm_bom_child ON scm_db.rm_bom (child_item_id);

-- 상위 품목별 스냅샷 버전. rm_bom 행에 두지 않는 이유 — 구성품이 전부 빠지면 행이
-- 하나도 남지 않아 버전을 둘 곳이 없고, 그 뒤에 늦게 온 옛 스냅샷이 빈 BOM을 되살린다
CREATE TABLE scm_db.rm_bom_snapshot (
    parent_item_id BIGINT        PRIMARY KEY,
    version        BIGINT        NOT NULL,
    synced_at      TIMESTAMPTZ   NOT NULL
);
