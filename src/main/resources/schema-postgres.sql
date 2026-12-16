-- 운영(Postgres)에서 뜰 때마다 먼저 돈다(application-prod.yaml 의 spring.sql.init). 표 검사(validate) 전에 새 열을 더한다.
-- 처음 띄우는 빈 DB 에는 표가 아직 없어 IF EXISTS 로 넘어간다(그때는 DDL_AUTO=update 로 한 번 띄운다)
ALTER TABLE IF EXISTS member ADD COLUMN IF NOT EXISTS kicked boolean;
ALTER TABLE IF EXISTS member ADD COLUMN IF NOT EXISTS arrive_on date;
ALTER TABLE IF EXISTS member ADD COLUMN IF NOT EXISTS leave_on date;
ALTER TABLE IF EXISTS expense ADD COLUMN IF NOT EXISTS spent_on date;
