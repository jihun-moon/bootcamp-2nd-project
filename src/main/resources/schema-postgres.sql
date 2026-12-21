-- 운영(Postgres)에서 뜰 때마다 먼저 돈다(application-prod.yaml 의 spring.sql.init). 표 검사(validate) 전에 새 열을 더한다.
-- 처음 띄우는 빈 DB 에는 표가 아직 없어 IF EXISTS 로 넘어간다(그때는 DDL_AUTO=update 로 한 번 띄운다)
ALTER TABLE IF EXISTS member ADD COLUMN IF NOT EXISTS kicked boolean;
ALTER TABLE IF EXISTS member ADD COLUMN IF NOT EXISTS arrive_on date;
ALTER TABLE IF EXISTS member ADD COLUMN IF NOT EXISTS leave_on date;
ALTER TABLE IF EXISTS expense ADD COLUMN IF NOT EXISTS spent_on date;
-- 설문 "하고 싶은 일"(두 개까지). 뜰 때 표 검사 전에 표가 있어야 해서 여기서 만든다.
-- 빈 DB 에서도 깨지지 않게 survey_answer 를 가리키는 외래 키는 걸지 않는다(설문 삭제는 엔티티로 지워 이 줄도 같이 지워진다)
CREATE TABLE IF NOT EXISTS survey_want (
    survey_answer_id bigint NOT NULL,
    chore varchar(255) NOT NULL,
    PRIMARY KEY (survey_answer_id, chore)
);
-- 일 종류에 장보기·사진·음악을 더해서, 처음 표를 만들 때 붙은 옛 값 셋만 받는 검사를 뗀다
ALTER TABLE IF EXISTS survey_avoid DROP CONSTRAINT IF EXISTS survey_avoid_chore_check;
