-- demand의 master Read-Model.
--
-- demand가 master에 묻는 것은 하나뿐이다 — "이 품목이 있는가"(수요계획 등록 검증).
-- 그 한 번 때문에 master가 멈추면 수요계획 등록이 503으로 멈췄다. production(V11)과 같은
-- 방식으로 끊는다.
--
-- 컬럼을 품목 전체로 둔 이유는 대조 때문이다. master·scm·production과 같은 식으로 체크섬을
-- 계산해야 네 곳의 요약이 서로 비교 가능하다. 지금 읽는 것은 item_id와 is_deleted뿐이다.

-- demand는 지금까지 구독하는 이벤트가 없어 이 테이블이 없었다 (V8은 production·scm에만 만들었다)
CREATE TABLE demand_db.processed_event (
    event_id       UUID          PRIMARY KEY,
    topic          VARCHAR(100)  NOT NULL,
    aggregate_type VARCHAR(50)   NOT NULL,
    aggregate_id   BIGINT        NOT NULL,
    processed_at   TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE INDEX idx_pe_processed_at ON demand_db.processed_event (processed_at);

CREATE TABLE demand_db.rm_item (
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
