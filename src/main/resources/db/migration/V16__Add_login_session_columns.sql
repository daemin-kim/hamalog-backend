-- V16: 로그인 세션(sid) — 세션 종료가 실제 로그아웃이 되도록 (hamalog-app ux/gaps.md G-I1·G-I2·G-I3)
-- 로그인할 때마다 세션 ID 를 만들어 login_history 성공 행·refresh token·JWT(sid 클레임)에 같이 남긴다.
-- 세션을 끝내면 그 세션의 refresh token 을 폐기하고 access token 은 sid 로 즉시 막는다.
-- (H2 로도 문법 확인할 수 있게 변경마다 문장을 나눈다)

-- refresh token 이 속한 세션. 로테이션해도 같은 값이 이어진다. 세션 도입 전 토큰은 NULL (다음 갱신 때 새 세션으로 옮겨짐)
ALTER TABLE refresh_tokens ADD COLUMN session_id VARCHAR(100) NULL COMMENT '로그인 세션 ID (JWT sid, login_history.session_id)';
-- 폐기 시각: 동시 갱신 경합(폐기 직후 재사용)과 탈취 재사용을 구분한다
ALTER TABLE refresh_tokens ADD COLUMN revoked_at DATETIME NULL COMMENT '폐기 시각 (로테이션·세션 종료)';
-- 세션 단위 폐기는 이 인덱스로만 잠근다 (회원 단위 일괄 UPDATE 가 교착을 일으켰다)
CREATE INDEX idx_refresh_tokens_session_id ON refresh_tokens (session_id);

-- 사람이 읽는 기기 이름 ("iPhone · 하마로그 앱", "Chrome · Mac") — 로그인 때 User-Agent·X-Client 로 만든다
ALTER TABLE login_history ADD COLUMN device_name VARCHAR(100) NULL COMMENT '사람이 읽는 기기 이름';
-- 세션이 마지막으로 토큰을 갱신한 시각
ALTER TABLE login_history ADD COLUMN last_active_at DATETIME NULL COMMENT '마지막 토큰 갱신 시각';
-- 세션 만료 시각 = 마지막 refresh token 만료 (refresh token 없는 웹 로그인은 access token 만료)
ALTER TABLE login_history ADD COLUMN expires_at DATETIME NULL COMMENT '세션 만료 시각';
