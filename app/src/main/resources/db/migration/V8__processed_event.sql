-- MSA ② — 소비자 멱등성 테이블. 구독 측 스키마에 하나씩.
--
-- production은 master·demand를, scm은 master·production을 구독한다(ERD PART 2).
-- master와 demand는 구독하는 이벤트가 없어 만들지 않는다.
--
-- event_id가 PK인 것이 전부다. EventConsumerGuard가 INSERT ... ON CONFLICT DO NOTHING으로
-- 넣고, 0행이면 이미 처리한 이벤트로 본다. 조회 후 삽입과 달리 동시에 두 번 와도 한쪽만
-- 통과한다.
--
-- 기록과 Read-Model 반영이 한 트랜잭션이라, 반영이 실패하면 이 행도 남지 않는다.

CREATE TABLE production_db.processed_event (
    event_id       UUID          PRIMARY KEY,
    topic          VARCHAR(100)  NOT NULL,
    aggregate_type VARCHAR(50)   NOT NULL,
    aggregate_id   BIGINT        NOT NULL,
    processed_at   TIMESTAMPTZ   NOT NULL DEFAULT now()
);

-- 오래된 기록 정리용. 재전달 창을 넘긴 행은 중복 판정에 쓰이지 않는다
CREATE INDEX idx_pe_processed_at ON production_db.processed_event (processed_at);

CREATE TABLE scm_db.processed_event (
    event_id       UUID          PRIMARY KEY,
    topic          VARCHAR(100)  NOT NULL,
    aggregate_type VARCHAR(50)   NOT NULL,
    aggregate_id   BIGINT        NOT NULL,
    processed_at   TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE INDEX idx_pe_processed_at ON scm_db.processed_event (processed_at);
