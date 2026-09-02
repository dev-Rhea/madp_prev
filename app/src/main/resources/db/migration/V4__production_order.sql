-- 생산순서 테이블과 시퀀스.
--
-- 순번은 간격 채번(1000, 2000, 3000…)이다. Drag&Drop으로 한 건을 옮길 때 인접 두
-- 항목의 중간값 하나만 UPDATE하면 되므로 전체 재정렬이 필요 없다.
--
-- PK는 시퀀스다. 하루 480대 × 라인 수를 bulk insert하는데 IDENTITY는 생성 키를
-- 받으려고 매 행마다 즉시 insert를 날려 배치를 막는다.

-- INCREMENT 500은 엔티티의 allocationSize와 맞춘 값이다. 근거는 V2 주석에 있다.
CREATE SEQUENCE IF NOT EXISTS production_db.production_order_seq
    START WITH 500 INCREMENT BY 500;

CREATE TABLE IF NOT EXISTS production_db.production_order (
    production_order_id BIGINT       PRIMARY KEY,
    production_plan_id  BIGINT       NOT NULL,
    plant_id            BIGINT       NOT NULL,
    line_id             BIGINT       NOT NULL,
    item_id             BIGINT       NOT NULL,
    variant_id          BIGINT,
    plan_date           DATE         NOT NULL,
    qty                 NUMERIC(15,3) NOT NULL,
    sequence_no         BIGINT       NOT NULL,
    setup_group         VARCHAR(50),
    option_code         VARCHAR(50),
    planned_start       TIMESTAMP,
    planned_end         TIMESTAMP,
    status              VARCHAR(20)  NOT NULL,
    version             BIGINT       NOT NULL DEFAULT 0,
    -- Instant는 TIMESTAMPTZ다. Hibernate 7의 PostgreSQLDialect가 TIMESTAMP_UTC를
    -- TIMESTAMP_WITH_TIMEZONE으로 매핑한다 -- planned_start/end는 LocalDateTime이라
    -- 그냥 TIMESTAMP인 것과 대비된다
    created_at          TIMESTAMPTZ  NOT NULL,
    created_by          VARCHAR(50),
    updated_at          TIMESTAMPTZ  NOT NULL,
    updated_by          VARCHAR(50)
);

-- 순번은 라인·일자 안에서만 유일하다. 이 제약이 없으면 재생성이 겹칠 때
-- 같은 자리에 두 오더가 앉아 순서라는 개념이 사라진다
CREATE UNIQUE INDEX IF NOT EXISTS uk_po_line_date_seq
    ON production_db.production_order (line_id, plan_date, sequence_no);

-- 조회의 주 경로이자 커서 페이징 축
CREATE INDEX IF NOT EXISTS idx_po_line_date_seq
    ON production_db.production_order (line_id, plan_date, sequence_no);

CREATE INDEX IF NOT EXISTS idx_po_plan
    ON production_db.production_order (production_plan_id);

CREATE INDEX IF NOT EXISTS idx_po_plant_date
    ON production_db.production_order (plant_id, plan_date, status);
