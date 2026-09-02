-- MRP 결과 테이블의 PK를 IDENTITY에서 시퀀스로 바꾼다.
--
-- IDENTITY는 Hibernate가 생성 키를 받으려고 매 행마다 즉시 insert를 날리게 만들어
-- JDBC 배치를 원천적으로 막는다. 50만 행이면 왕복 50만 번이다.
--
-- 이유가 하나 더 있고 이쪽이 더 결정적이다 - mrp_pegging이 mrp_result_id를 가리키므로
-- 결과 행의 ID를 저장 전에 알아야 되읽기 없이 근거를 붙일 수 있다.
--
-- INCREMENT 500은 엔티티의 allocationSize와 맞춘 값이다. 반드시 같아야 한다.
--
--   Hibernate의 PooledOptimizer는 nextval이 돌려준 값을 블록의 "끝"으로 보고
--   hi-499 .. hi 를 자기 것으로 쓴다. INCREMENT가 1이면 두 번째 호출에서
--   hi=2, 시작값 2-499=-497이 되어 음수 ID가 나오고 이미 발급한 1, 2와 충돌한다.
--
--   Hibernate 7은 이 불일치를 부팅 때 잡는다 - SequenceMismatchStrategy 기본값이
--   EXCEPTION이라 컨텍스트가 아예 뜨지 않는다. 조용히 깨지지는 않지만,
--   맞추지 않으면 애플리케이션이 시작하지 못한다.
--
-- START 500인 이유. PooledOptimizer에는 첫 블록 보호 장치가 있어서
-- (hi < incrementSize || hi == initialValue)면 블록을 hi 하나로 줄인다.
-- START 1이면 첫 호출이 1을 돌려주며 이 분기를 타고, JDBC 쪽에서 같은 규칙을
-- 흉내 내야 한다. 500에서 시작하면 첫 호출이 500이라 분기를 타지 않고
-- 양쪽 모두 "hi-499 .. hi"라는 규칙 하나만 지키면 된다.
--
-- CACHE는 여기에 쓰지 않는다. allocationSize와 무관한 개념이고 - 세션마다
-- CACHE x INCREMENT 만큼 미리 떼어 가므로 - INCREMENT 500과 함께 쓰면
-- 세션 하나가 수십만 개를 버린다.

CREATE SEQUENCE IF NOT EXISTS scm_db.mrp_result_seq    START WITH 500 INCREMENT BY 500;
CREATE SEQUENCE IF NOT EXISTS scm_db.mrp_pegging_seq   START WITH 500 INCREMENT BY 500;
CREATE SEQUENCE IF NOT EXISTS scm_db.mrp_exception_seq START WITH 500 INCREMENT BY 500;

-- 커서 페이징 전용 인덱스. lookup 인덱스는 선두가 item_id라
-- (require_date, mrp_result_id) 순서 스캔에 쓰이지 않는다.
CREATE INDEX IF NOT EXISTS idx_mrp_result_cursor
    ON scm_db.mrp_result (mrp_plan_id, require_date, mrp_result_id);
