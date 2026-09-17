-- MSA ① — Transactional Outbox 테이블. 발행 측 4개 스키마에 하나씩.
--
-- 도메인 상태를 바꾸는 트랜잭션 안에서 이벤트를 여기에 쓴다(OutboxWriter). 둘이 한 커밋으로
-- 묶여 "상태는 바뀌었는데 이벤트가 없다"가 불가능해진다. 이번 슬라이스는 기록까지이고,
-- published_at을 채우는 릴레이는 아직 없다 — 모놀리식 안의 전달은 기존 AFTER_COMMIT
-- 리스너가 계속 맡는다.
--
-- scm_db는 지금 발행하는 이벤트가 없지만 함께 만든다. ERD PART 2가 네 스키마 모두를 발행
-- 측으로 정했고, 서비스를 나눌 때 스키마마다 같은 모양이어야 릴레이 하나로 돈다.
--
-- event_id는 소비자 processed_event의 키다. 재발행해도 같은 값이어야 중복으로 걸러지므로
-- UNIQUE로 못박는다.

CREATE TABLE master_db.outbox_event (
    outbox_id      BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id       UUID          NOT NULL UNIQUE,
    event_type     VARCHAR(100)  NOT NULL,
    topic          VARCHAR(100)  NOT NULL,
    partition_key  VARCHAR(120)  NOT NULL,
    aggregate_type VARCHAR(50)   NOT NULL,
    aggregate_id   BIGINT        NOT NULL,
    version        BIGINT,
    payload        JSONB         NOT NULL,
    trace_id       VARCHAR(64),
    occurred_at    TIMESTAMPTZ   NOT NULL,
    published_at   TIMESTAMPTZ,
    retry_count    INTEGER       NOT NULL DEFAULT 0
);

-- 미발행 건만 담는 부분 인덱스. 릴레이가 발행하면 행이 인덱스에서 빠지므로 크기가
-- 전체 이력이 아니라 밀린 건수만큼만 유지된다
CREATE INDEX idx_outbox_unpublished ON master_db.outbox_event (outbox_id)
    WHERE published_at IS NULL;

CREATE TABLE demand_db.outbox_event (
    outbox_id      BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id       UUID          NOT NULL UNIQUE,
    event_type     VARCHAR(100)  NOT NULL,
    topic          VARCHAR(100)  NOT NULL,
    partition_key  VARCHAR(120)  NOT NULL,
    aggregate_type VARCHAR(50)   NOT NULL,
    aggregate_id   BIGINT        NOT NULL,
    version        BIGINT,
    payload        JSONB         NOT NULL,
    trace_id       VARCHAR(64),
    occurred_at    TIMESTAMPTZ   NOT NULL,
    published_at   TIMESTAMPTZ,
    retry_count    INTEGER       NOT NULL DEFAULT 0
);

-- 미발행 건만 담는 부분 인덱스. 릴레이가 발행하면 행이 인덱스에서 빠지므로 크기가
-- 전체 이력이 아니라 밀린 건수만큼만 유지된다
CREATE INDEX idx_outbox_unpublished ON demand_db.outbox_event (outbox_id)
    WHERE published_at IS NULL;

CREATE TABLE production_db.outbox_event (
    outbox_id      BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id       UUID          NOT NULL UNIQUE,
    event_type     VARCHAR(100)  NOT NULL,
    topic          VARCHAR(100)  NOT NULL,
    partition_key  VARCHAR(120)  NOT NULL,
    aggregate_type VARCHAR(50)   NOT NULL,
    aggregate_id   BIGINT        NOT NULL,
    version        BIGINT,
    payload        JSONB         NOT NULL,
    trace_id       VARCHAR(64),
    occurred_at    TIMESTAMPTZ   NOT NULL,
    published_at   TIMESTAMPTZ,
    retry_count    INTEGER       NOT NULL DEFAULT 0
);

-- 미발행 건만 담는 부분 인덱스. 릴레이가 발행하면 행이 인덱스에서 빠지므로 크기가
-- 전체 이력이 아니라 밀린 건수만큼만 유지된다
CREATE INDEX idx_outbox_unpublished ON production_db.outbox_event (outbox_id)
    WHERE published_at IS NULL;

CREATE TABLE scm_db.outbox_event (
    outbox_id      BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id       UUID          NOT NULL UNIQUE,
    event_type     VARCHAR(100)  NOT NULL,
    topic          VARCHAR(100)  NOT NULL,
    partition_key  VARCHAR(120)  NOT NULL,
    aggregate_type VARCHAR(50)   NOT NULL,
    aggregate_id   BIGINT        NOT NULL,
    version        BIGINT,
    payload        JSONB         NOT NULL,
    trace_id       VARCHAR(64),
    occurred_at    TIMESTAMPTZ   NOT NULL,
    published_at   TIMESTAMPTZ,
    retry_count    INTEGER       NOT NULL DEFAULT 0
);

-- 미발행 건만 담는 부분 인덱스. 릴레이가 발행하면 행이 인덱스에서 빠지므로 크기가
-- 전체 이력이 아니라 밀린 건수만큼만 유지된다
CREATE INDEX idx_outbox_unpublished ON scm_db.outbox_event (outbox_id)
    WHERE published_at IS NULL;
