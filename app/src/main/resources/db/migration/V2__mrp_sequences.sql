-- MRP 결과 테이블의 PK를 IDENTITY에서 시퀀스로 바꾼다.
--
-- IDENTITY는 Hibernate가 생성 키를 받으려고 매 행마다 즉시 insert를 날리게 만들어
-- JDBC 배치를 원천적으로 막는다. 50만 행이면 왕복 50만 번이다.
--
-- 이유가 하나 더 있고 이쪽이 더 결정적이다 — mrp_pegging이 mrp_result_id를 가리키므로
-- 결과 행의 ID를 저장 전에 알아야 되읽기 없이 근거를 붙일 수 있다.
--
-- CACHE 500은 애플리케이션의 allocationSize와 맞춘 값이다. 어긋나면 ID가 건너뛰거나
-- 충돌한다. 한쪽만 바꾸지 말 것.

CREATE SEQUENCE IF NOT EXISTS scm_db.mrp_result_seq    START 1 INCREMENT 1 CACHE 500;
CREATE SEQUENCE IF NOT EXISTS scm_db.mrp_pegging_seq   START 1 INCREMENT 1 CACHE 500;
CREATE SEQUENCE IF NOT EXISTS scm_db.mrp_exception_seq START 1 INCREMENT 1 CACHE 500;

-- 커서 페이징 전용 인덱스. lookup 인덱스는 선두가 item_id라
-- (require_date, mrp_result_id) 순서 스캔에 쓰이지 않는다.
CREATE INDEX IF NOT EXISTS idx_mrp_result_cursor
    ON scm_db.mrp_result (mrp_plan_id, require_date, mrp_result_id);
