-- production의 master Read-Model (ERD PART 2 — production_db 추가 테이블).
--
-- master를 떼어 낸 뒤(MSA ④) production은 품목·라인·캘린더를 HTTP로 읽었고, master가 멈추면
-- 계획 등록과 생산순서가 503으로 멈췄다. 이 테이블들이 그 의존을 없앤다.
--
-- scm Read-Model(V9 · V10)과 같은 규칙이다 — master 스냅샷 이벤트로만 채우고 고치는 API는
-- 없다. 서비스마다 자기 Read-Model을 가진다. scm_db의 것을 같이 읽지 않는다.

CREATE TABLE production_db.rm_item (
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

-- 비활성 라인도 담는다. 비활성화도 상태이고, 조회가 거른다
CREATE TABLE production_db.rm_line (
    line_id        BIGINT        PRIMARY KEY,
    version        BIGINT        NOT NULL,
    plant_id       BIGINT,
    line_code      VARCHAR(50)   NOT NULL,
    name           VARCHAR(200),
    daily_capacity NUMERIC(15,3),
    setup_group    VARCHAR(50),
    is_active      BOOLEAN       NOT NULL,
    synced_at      TIMESTAMPTZ   NOT NULL
);

CREATE INDEX idx_rm_line_plant ON production_db.rm_line (plant_id, is_active);

CREATE TABLE production_db.rm_calendar_day (
    plant_id       BIGINT      NOT NULL,
    calendar_date  DATE        NOT NULL,
    is_working_day BOOLEAN     NOT NULL,
    PRIMARY KEY (plant_id, calendar_date)
);

CREATE TABLE production_db.rm_calendar_snapshot (
    aggregate_id BIGINT       PRIMARY KEY,
    plant_id     BIGINT       NOT NULL,
    year_month   VARCHAR(7)   NOT NULL,
    version      BIGINT       NOT NULL,
    synced_at    TIMESTAMPTZ  NOT NULL
);
