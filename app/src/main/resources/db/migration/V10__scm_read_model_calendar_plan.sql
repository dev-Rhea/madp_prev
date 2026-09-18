-- MSA ③ 2차 — scm Read-Model의 나머지 둘. 캘린더와 확정 생산계획.
--
-- V9와 같은 규칙이다. 스냅샷 이벤트(master.calendar.snapshot, production.plan.snapshot)로만
-- 채우고, 고치는 API는 없다. 이것까지 채우면 MRP가 다른 모듈의 테이블을 하나도 읽지 않는다.

-- 등록일만 담는다. 없는 날은 미등록이다 — 평일로 채우지 않는다
CREATE TABLE scm_db.rm_calendar_day (
    plant_id       BIGINT      NOT NULL,
    calendar_date  DATE        NOT NULL,
    is_working_day BOOLEAN     NOT NULL,
    PRIMARY KEY (plant_id, calendar_date)
);

-- (공장, 월)별 스냅샷 버전. aggregate_id는 plantId × 1,000,000 + yyyyMM이다
-- (CalendarSnapshotEvent.aggregateIdOf). 봉투의 키가 숫자 하나라 접어서 쓴다
CREATE TABLE scm_db.rm_calendar_snapshot (
    aggregate_id BIGINT       PRIMARY KEY,
    plant_id     BIGINT       NOT NULL,
    year_month   VARCHAR(7)   NOT NULL,
    version      BIGINT       NOT NULL,
    synced_at    TIMESTAMPTZ  NOT NULL
);

-- 확정된 생산계획만. DRAFT는 발행되지 않는다 — scm에게는 존재하지 않는 계획이다
CREATE TABLE scm_db.rm_production_plan (
    production_plan_id BIGINT        PRIMARY KEY,
    version            BIGINT        NOT NULL,
    plant_id           BIGINT        NOT NULL,
    line_id            BIGINT,
    item_id            BIGINT        NOT NULL,
    variant_id         BIGINT,
    plan_date          DATE          NOT NULL,
    planned_qty        NUMERIC(15,3) NOT NULL,
    synced_at          TIMESTAMPTZ   NOT NULL
);

-- MRP가 (공장, 구간)으로 최상위 수요를 모은다
CREATE INDEX idx_rm_pp_plant_date ON scm_db.rm_production_plan (plant_id, plan_date);
